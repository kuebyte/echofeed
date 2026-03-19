package com.echofeed.collector;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import com.echofeed.collector.config.DynamicCollectorConfigService;
import com.echofeed.collector.config.EventCollectorProperties;
import com.echofeed.collector.constant.CollectorConstants;
import com.echofeed.collector.constant.FrequencyTimeWindow;
import com.echofeed.collector.enums.CollectorErrorCode;
import com.echofeed.collector.enums.FrequencyDimension;
import com.echofeed.collector.exception.FrequencyRankingUnavailableException;
import com.echofeed.collector.interceptor.RequestBodySizeLimitFilter;
import com.echofeed.collector.manager.CollectorAuthManager;
import com.echofeed.collector.manager.FrequencyGuardDecision;
import com.echofeed.collector.manager.FrequencyGuardLimits;
import com.echofeed.collector.manager.FrequencyMonitoringStore;
import com.echofeed.collector.manager.FrequencyUpdate;
import com.echofeed.collector.mq.EventTopicProducer;
import com.echofeed.collector.vo.FrequencyRankEntryVO;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * event-collector 端到端 HTTP 集成测试（无 Nacos/Redis/Kafka 离线执行），
 * 覆盖外部上报单次反序列化契约（sendBeacon text/plain、裸数组、{events:[]}、{data:[]}）、
 * 10 MiB 413 保护、500 真实状态码修复、内部频控榜单 ApiResponse 与 Cache-Control: no-store、
 * OpenFeign 远端验签及动态配置热刷新。
 */
@SpringBootTest(classes = {EventCollectorApplication.class, EventCollectorWebIntegrationTest.TestBeans.class})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EventCollectorWebIntegrationTest {

    private static final String JWT_SECRET = "dev-only-change-me-jwt-secret-32chars";
    private static final String JWT_ISSUER = "echofeed-account";
    private static final String INTERNAL_TOKEN = "dev-only-change-me-internal-token";
    private static final String TEST_DCC_SOURCE = "test-dcc-event-collector";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DynamicCollectorConfigService dynamicConfigService;

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private InMemoryTopicProducer topicProducer;

    @Autowired
    private InMemoryFrequencyStore frequencyStore;

    @Autowired
    private EventCollectorProperties collectorProperties;

    private final JwtTokenProvider jwtTokenProvider = new JwtTokenProvider(JWT_SECRET, JWT_ISSUER);
    private final JwtTokenVerifier jwtTokenVerifier = new JwtTokenVerifier(JWT_SECRET, JWT_ISSUER);

    @BeforeEach
    void resetState() {
        topicProducer.reset();
        frequencyStore.reset();
        collectorProperties.getAuth().setAllowAnonymous(true);
        collectorProperties.getAuth().setRejectInvalidToken(false);
        collectorProperties.getAuth().setVerifyRemote(false);
        collectorProperties.setMaxRequestBodyBytes(CollectorConstants.MAX_REQUEST_BODY_BYTES);

        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("echofeed.dcc.collector.routing.community_scenes[0]", "discover");
        defaults.put("echofeed.dcc.collector.routing.community_scenes[1]", "featured");
        defaults.put("echofeed.dcc.collector.routing.topics.community", "community.track.events");
        defaults.put("echofeed.dcc.collector.routing.topics.duration", "track.page.duration");
        defaults.put("echofeed.dcc.collector.routing.topics.general", "track.general.events");
        defaults.put("echofeed.dcc.collector.routing.topics.user_profile", "track.user.profile");
        defaults.put("echofeed.dcc.collector.routing.profile_types[0]", "profile_set");
        defaults.put("echofeed.dcc.collector.routing.profile_types[1]", "profile_unset");
        defaults.put("echofeed.dcc.collector.routing.max_send_attempts", 3);
        defaults.put("echofeed.dcc.collector.frequency_guard.enforce", false);
        defaults.put("echofeed.dcc.collector.frequency_guard.max_events_per_minute", 300);
        defaults.put("echofeed.dcc.collector.frequency_guard.max_device_events_per_minute", 600);
        defaults.put("echofeed.dcc.collector.frequency_guard.top_limit", 500);
        defaults.put("echofeed.dcc.collector.frequency_guard.whitelist_uids", "");
        defaults.put("echofeed.dcc.collector.auth_policy.reject_invalid_token", false);
        publishDynamicProperties(defaults);
    }

    private void publishDynamicProperties(Map<String, Object> properties) {
        MutablePropertySources sources = environment.getPropertySources();
        Set<String> changedKeys = new LinkedHashSet<>();
        PropertySource<?> existing = sources.get(TEST_DCC_SOURCE);
        if (existing instanceof EnumerablePropertySource<?> enumerable) {
            Collections.addAll(changedKeys, enumerable.getPropertyNames());
        }
        changedKeys.addAll(properties.keySet());
        MapPropertySource replacement = new MapPropertySource(TEST_DCC_SOURCE, new LinkedHashMap<>(properties));
        if (existing != null) {
            sources.replace(TEST_DCC_SOURCE, replacement);
        } else {
            sources.addFirst(replacement);
        }
        eventPublisher.publishEvent(new EnvironmentChangeEvent(changedKeys));
    }

    @Test
    void shouldRespondHealthzAndCorsPreflightWithoutAuth() throws Exception {
        // 1. 无 Origin 请求：保留链路响应头，绝不输出非法 "*" + "Allow-Credentials: true" 组合
        mockMvc.perform(get("/healthz"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(header().exists("X-Span-Id"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"))
                .andExpect(jsonPath("$.status").value("ok"));

        mockMvc.perform(options("/api/v1/events/batch"))
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(header().exists("X-Span-Id"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));

        // 2. 携带 Origin 请求：精确回显具体源并允许凭据
        String origin = "http://localhost:5173";
        mockMvc.perform(get("/healthz").header("Origin", origin))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(header().exists("X-Span-Id"))
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        mockMvc.perform(options("/api/v1/events/batch")
                        .header("Origin", origin)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(header().exists("X-Span-Id"))
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("POST")))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("Authorization")));

        assertThat(frequencyStore.submissions).isEmpty();
    }

    @Test
    void shouldDeliverSevenCommunityEventsAndPreserve64BitPostId() throws Exception {
        String accessToken = jwtTokenProvider.signAccessToken(100001L, "demo_user", "user", Duration.ofHours(1));
        String batchBody = """
                {
                  "events": [
                    {"event":"community_page_view","scene":"discover","user_id":"999999","device_id":"dev_abc123","timestamp":1766060000,"properties":{"post_id":"0"}},
                    {"event":"community_post_exposure","scene":"discover","user_id":"999999","device_id":"dev_abc123","timestamp":1766060001,"properties":{"post_id":9007199254740995,"session_id":"sess_1"}},
                    {"event":"community_post_click","properties":{"scene":"discover","post_id":"9007199254740995","uid":"888888"},"device_id":"dev_abc123","timestamp":1766060002},
                    {"event":"community_post_view","scene":"discover","device_id":"dev_abc123","timestamp":1766060003,"properties":{"post_id":"9007199254740995"}},
                    {"event":"community_post_finish_read","scene":"discover","device_id":"dev_abc123","timestamp":1766060004,"properties":{"post_id":"9007199254740995"}},
                    {"event":"community_post_like","scene":"featured","device_id":"dev_abc123","timestamp":1766060005,"properties":{"post_id":"9007199254740995","action":"like"}},
                    {"event":"community_post_stay","properties":{"scene":"featured","post_id":"9007199254740995","duration_sec":45},"device_id":"dev_abc123","timestamp":1766060006}
                  ]
                }
                """;

        mockMvc.perform(post("/api/v1/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .content(batchBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("SUCCESS"))
                .andExpect(jsonPath("$.response_time").isNumber())
                .andExpect(jsonPath("$.data").isMap());

        List<String> communityMessages = topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY);
        assertThat(communityMessages).hasSize(7);

        JsonNode exposure = objectMapper.readTree(communityMessages.get(1));
        assertThat(exposure.get("event").asText()).isEqualTo("community_post_exposure");
        assertThat(exposure.get("user_id").asText()).isEqualTo("100001");
        assertThat(exposure.get("device_id").asText()).isEqualTo("dev_abc123");
        assertThat(exposure.get("properties").get("post_id").asLong()).isEqualTo(9007199254740995L);

        JsonNode click = objectMapper.readTree(communityMessages.get(2));
        assertThat(click.get("user_id").asText()).isEqualTo("100001");
        assertThat(click.get("properties").get("uid").asText()).isEqualTo("100001");

        JsonNode stay = objectMapper.readTree(communityMessages.get(6));
        assertThat(stay.get("properties").get("scene").asText()).isEqualTo("featured");
        assertThat(stay.get("properties").get("duration_sec").asInt()).isEqualTo(45);

        assertThat(frequencyStore.submissions).hasSize(1);
        assertThat(frequencyStore.submissions.get(0)).anyMatch(u ->
                u.dimension() == FrequencyDimension.UID && "100001".equals(u.member()) && u.delta() == 7L);
        assertThat(frequencyStore.submissions.get(0)).anyMatch(u ->
                u.dimension() == FrequencyDimension.DEVICE_ID && "dev_abc123".equals(u.member()) && u.delta() == 7L);
    }

    @Test
    void shouldHandleSendBeaconTextPlainGuestSanitizationAndInvalidTokenPolicySwitch() throws Exception {
        // 1. 游客通过 navigator.sendBeacon（text/plain;charset=UTF-8）携带伪造 user_id/distinct_id 上报
        String guestBody = "{\"event\":\"community_post_exposure\",\"scene\":\"discover\",\"user_id\":\"100001\",\"distinct_id\":\"100001\",\"device_id\":\"dev_guest\",\"properties\":{\"uid\":\"100001\",\"post_id\":\"777\"}}";
        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
                        .content(guestBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 同时验证 sendBeacon text/plain 批量裸数组上报
        mockMvc.perform(post("/api/v1/events/batch")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("[{\"event\":\"community_post_click\",\"scene\":\"discover\",\"device_id\":\"dev_beacon_batch\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        List<String> msgs = topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY);
        assertThat(msgs).hasSize(2);
        JsonNode guestDelivered = objectMapper.readTree(msgs.get(0));
        assertThat(guestDelivered.has("user_id")).isFalse();
        assertThat(guestDelivered.has("distinct_id")).isFalse();
        assertThat(guestDelivered.get("properties").has("uid")).isFalse();
        assertThat(guestDelivered.get("device_id").asText()).isEqualTo("dev_guest");

        // 游客绝不污染 UID 频控榜
        assertThat(frequencyStore.submissions.get(0)).noneMatch(u -> u.dimension() == FrequencyDimension.UID);
        assertThat(frequencyStore.submissions.get(0)).anyMatch(u ->
                u.dimension() == FrequencyDimension.DEVICE_ID && "dev_guest".equals(u.member()) && u.delta() == 1L);

        // 2. 非法 Token 在 reject_invalid_token=false 时降级匿名放行并清空伪造 user_id
        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token")
                        .content("{\"event\":\"community_post_click\",\"scene\":\"discover\",\"user_id\":\"888888\",\"device_id\":\"dev_bad_tok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        JsonNode degradedDelivered = objectMapper.readTree(topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY).get(2));
        assertThat(degradedDelivered.has("user_id")).isFalse();

        // 3. 热更新开启 auth_policy.reject_invalid_token=true 后，非法 Token 必须由异常处理器返回 HTTP 401 code=100406
        publishDynamicProperties(Map.of("echofeed.dcc.collector.auth_policy.reject_invalid_token", true));
        assertThat(dynamicConfigService.effectiveRejectInvalidToken()).isTrue();
        int countBeforeReject = topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY).size();
        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token")
                        .content("{\"event\":\"community_post_click\",\"scene\":\"discover\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_AUTH_FAIL.getCode()));
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY)).hasSize(countBeforeReject);
    }

    @Test
    void shouldSupportBatchFormatsDurationTopicRejectMalformedAndReturnRealHttp500OnUnexpectedError() throws Exception {
        // data 包裹格式
        mockMvc.perform(post("/api/v1/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"data\":[{\"event\":\"community_post_view\",\"scene\":\"featured\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY)).hasSize(1);

        // 裸数组、空数组、null
        mockMvc.perform(post("/api/v1/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/v1/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("null"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // duration/batch 无条件投递至 track.page.duration
        mockMvc.perform(post("/api/v1/events/duration/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"scene\":\"discover\",\"duration_sec\":30},{\"type\":\"profile_set\",\"duration_sec\":10}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_DURATION)).hasSize(2);

        // 非法批量对象（无 events/data）、events 非数组、损坏 JSON、空/空白请求体 -> 返回 HTTP 200 + status=400 + code=100400 且不提交频控
        frequencyStore.submissions.clear();
        for (String invalidBody : List.of("{\"event\":\"only_single\"}", "{\"events\":\"bad\"}", "[{\"event\":\"bad\"},")) {
            mockMvc.perform(post("/api/v1/events/batch")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalidBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_REQUEST.getCode()));
        }
        mockMvc.perform(post("/api/v1/events/report").content(""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_REQUEST.getCode()));
        mockMvc.perform(post("/api/v1/events/report").contentType(MediaType.TEXT_PLAIN).content("   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_REQUEST.getCode()));
        assertThat(frequencyStore.submissions).isEmpty();

        // 验证 500 内部未预期异常必须返回真实 HTTP 500（彻底修复原误返 HTTP 200 的缺陷）
        topicProducer.throwUnexpected = true;
        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\":\"community_post_click\",\"scene\":\"discover\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_SERVER.getCode()));
    }

    @Test
    void shouldEnforceFrequencyGuardBlockOverLimitAndExemptWhitelist() throws Exception {
        publishDynamicProperties(Map.of(
                "echofeed.dcc.collector.frequency_guard.enforce", true,
                "echofeed.dcc.collector.frequency_guard.max_events_per_minute", 2,
                "echofeed.dcc.collector.frequency_guard.max_device_events_per_minute", 100,
                "echofeed.dcc.collector.frequency_guard.whitelist_uids[0]", "500001"
        ));
        assertThat(dynamicConfigService.effectiveFrequencyGuard().enforce()).isTrue();

        String limitedToken = jwtTokenProvider.signAccessToken(200002L, "limited_user", "user", Duration.ofHours(1));
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/events/report")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + limitedToken)
                            .content("{\"event\":\"community_post_exposure\",\"scene\":\"discover\",\"device_id\":\"dev_lim\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY)).hasSize(2);

        // 第 3 次超限：返回 HTTP 429 code=100429，绝不投递到 Kafka
        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + limitedToken)
                        .content("{\"event\":\"community_post_exposure\",\"scene\":\"discover\",\"device_id\":\"dev_lim\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_RATE_LIMITED.getCode()));
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY)).hasSize(2);

        // 白名单用户 500001 即使一次批量上报 5 条也放行投递
        String whitelistToken = jwtTokenProvider.signAccessToken(500001L, "vip_user", "admin", Duration.ofHours(1));
        mockMvc.perform(post("/api/v1/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + whitelistToken)
                        .content("""
                                [
                                  {"event":"community_post_stay","scene":"discover","device_id":"dev_wl"},
                                  {"event":"community_post_stay","scene":"discover","device_id":"dev_wl"},
                                  {"event":"community_post_stay","scene":"discover","device_id":"dev_wl"},
                                  {"event":"community_post_stay","scene":"discover","device_id":"dev_wl"},
                                  {"event":"community_post_stay","scene":"discover","device_id":"dev_wl"}
                                ]
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY)).hasSize(7);
    }

    @Test
    void shouldServeInternalTop500EndpointsWithStandardApiResponseNoStoreAndAuth() throws Exception {
        Instant now = Instant.now();
        String currentMinute = FrequencyTimeWindow.formatMinute(now);
        String prevMinute = FrequencyTimeWindow.formatMinute(now.minus(Duration.ofMinutes(1)));
        String explicitMinute = FrequencyTimeWindow.formatMinute(now.minus(Duration.ofMinutes(3)));
        String futureMinute = FrequencyTimeWindow.formatMinute(now.plus(Duration.ofMinutes(5)));

        // 1. 缺少或错误 X-Internal-Token -> 由 InternalTokenValidator 抛 BusinessException + GlobalExceptionHandler 返标准 ApiResponse 401
        mockMvc.perform(get("/internal/v1/events/frequency/uid/top500"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CollectorConstants.CACHE_CONTROL_NO_STORE))
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(get("/internal/v1/events/frequency/device/top500")
                        .header(CollectorConstants.HEADER_INTERNAL_TOKEN, "wrong-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CollectorConstants.CACHE_CONTROL_NO_STORE))
                .andExpect(jsonPath("$.code").value(401));

        // 2. 显式 minute 查询 UID 榜单 -> 标准 ApiResponse<FrequencyRankingVO> + 单一 Cache-Control: no-store
        frequencyStore.seedRanking(explicitMinute, FrequencyDimension.UID, List.of(
                new FrequencyRankEntryVO("9007199254740993", 12L),
                new FrequencyRankEntryVO("10008", 3L)
        ));
        mockMvc.perform(get("/internal/v1/events/frequency/uid/top500")
                        .param("minute", explicitMinute)
                        .header(CollectorConstants.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().stringValues(HttpHeaders.CACHE_CONTROL, CollectorConstants.CACHE_CONTROL_NO_STORE))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.status").doesNotExist())
                .andExpect(jsonPath("$.data.minute").value(explicitMinute))
                .andExpect(jsonPath("$.data.items[0].id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.items[0].request_count").value(12))
                .andExpect(jsonPath("$.data.items[1].id").value("10008"));

        // 3. 省略 minute 且当前分钟为空时自动回退上一分钟
        frequencyStore.seedRanking(prevMinute, FrequencyDimension.DEVICE_ID, List.of(
                new FrequencyRankEntryVO("dev_prev_1", 9L)
        ));
        mockMvc.perform(get("/internal/v1/events/frequency/device/top500")
                        .header(CollectorConstants.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().stringValues(HttpHeaders.CACHE_CONTROL, CollectorConstants.CACHE_CONTROL_NO_STORE))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.minute").value(prevMinute))
                .andExpect(jsonPath("$.data.items[0].id").value("dev_prev_1"))
                .andExpect(jsonPath("$.data.items[0].request_count").value(9));

        // 4. 当前与上一分钟均为空时返回当前分钟与空数组 []
        frequencyStore.reset();
        mockMvc.perform(get("/internal/v1/events/frequency/device/top500")
                        .header(CollectorConstants.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.minute").value(currentMinute))
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.items").isEmpty());

        // 5. 非法格式与未来分钟返回标准 HTTP 400 + ApiResponse(code=400)
        mockMvc.perform(get("/internal/v1/events/frequency/uid/top500")
                        .param("minute", "202613010900")
                        .header(CollectorConstants.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CollectorConstants.CACHE_CONTROL_NO_STORE))
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(get("/internal/v1/events/frequency/device/top500")
                        .param("minute", futureMinute)
                        .header(CollectorConstants.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // 6. Redis 查询不可用返回标准 HTTP 503 + ApiResponse(code=503)
        frequencyStore.failReads = true;
        mockMvc.perform(get("/internal/v1/events/frequency/uid/top500")
                        .header(CollectorConstants.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, CollectorConstants.CACHE_CONTROL_NO_STORE))
                .andExpect(jsonPath("$.code").value(503));
    }

    @Test
    void shouldRejectAnonymousWhenDisabledBlockDeviceOverLimitAndRejectOversizedBody() throws Exception {
        // 1. 当 allow-anonymous=false 且缺失 Authorization 请求头时，返回 HTTP 401 code=100406
        collectorProperties.getAuth().setAllowAnonymous(false);
        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\":\"community_post_exposure\",\"scene\":\"discover\",\"device_id\":\"dev_anon\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_AUTH_FAIL.getCode()));
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY)).isEmpty();

        // 恢复允许匿名，验证游客按 Device 维度触发频控拦截（HTTP 429）
        collectorProperties.getAuth().setAllowAnonymous(true);
        publishDynamicProperties(Map.of(
                "echofeed.dcc.collector.frequency_guard.enforce", true,
                "echofeed.dcc.collector.frequency_guard.max_events_per_minute", 300,
                "echofeed.dcc.collector.frequency_guard.max_device_events_per_minute", 2
        ));

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/events/report")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"event\":\"community_post_exposure\",\"scene\":\"discover\",\"device_id\":\"dev_guest_cap\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }
        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\":\"community_post_exposure\",\"scene\":\"discover\",\"device_id\":\"dev_guest_cap\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_RATE_LIMITED.getCode()));
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY)).hasSize(2);

        // 2. 拦截模式下超过 10 MiB 的超大请求体直接返回 HTTP 413 code=100400
        byte[] oversized = new byte[CollectorConstants.MAX_REQUEST_BODY_BYTES + 16];
        java.util.Arrays.fill(oversized, (byte) 'a');
        mockMvc.perform(post("/api/v1/events/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_REQUEST.getCode()));
    }

    @Test
    void shouldEnforceBodySizeLimitInObservationModeChunkedStreamAndCustomLimit() throws Exception {
        // 1. 默认观测模式（enforce=false）下超过 10 MiB 的大包同样立即返回 HTTP 413，且保留链路与 CORS 响应头
        String origin = "http://localhost:5173";
        byte[] oversized = new byte[CollectorConstants.MAX_REQUEST_BODY_BYTES + 16];
        java.util.Arrays.fill(oversized, (byte) 'a');

        mockMvc.perform(post("/api/v1/events/batch")
                        .header("Origin", origin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(header().exists("X-Span-Id"))
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_REQUEST.getCode()));

        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_REQUEST.getCode()));
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_COMMUNITY)).isEmpty();

        // 2. 自定义体长上限校验
        collectorProperties.setMaxRequestBodyBytes(128);
        String validWithinLimit = "{\"event\":\"community_post_view\",\"scene\":\"discover\",\"device_id\":\"dev_small\"}";
        assertThat(validWithinLimit.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(128);
        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validWithinLimit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        byte[] customOversized = new byte[129];
        java.util.Arrays.fill(customOversized, (byte) 'b');
        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(customOversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_REQUEST.getCode()));

        // 3. 分块传输（Content-Length 未知为 -1）流式读取超限时由有界流立即中止并返回 413
        RequestBodySizeLimitFilter filter = new RequestBodySizeLimitFilter(() -> 64, objectMapper);
        MockHttpServletRequest rawChunked = new MockHttpServletRequest("POST", "/api/v1/events/batch");
        rawChunked.setContentType(MediaType.APPLICATION_JSON_VALUE);
        rawChunked.setContent("x".repeat(128).getBytes(StandardCharsets.UTF_8));
        HttpServletRequestWrapper unknownLengthRequest = new HttpServletRequestWrapper(rawChunked) {
            @Override
            public int getContentLength() {
                return -1;
            }

            @Override
            public long getContentLengthLong() {
                return -1L;
            }
        };
        MockHttpServletResponse chunkedResponse = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res)
                    throws java.io.IOException {
                req.getInputStream().readAllBytes();
            }
        };
        filter.doFilter(unknownLengthRequest, chunkedResponse, chain);
        assertThat(chunkedResponse.getStatus()).isEqualTo(413);
        JsonNode chunkedJson = objectMapper.readTree(chunkedResponse.getContentAsString(StandardCharsets.UTF_8));
        assertThat(chunkedJson.get("status").asInt()).isEqualTo(413);
        assertThat(chunkedJson.get("code").asInt()).isEqualTo(CollectorErrorCode.ERR_REQUEST.getCode());
    }

    @Test
    void shouldHotReloadRoutingAndGuardViaEnvironmentChangeEventAndRejectInvalidUpdates() throws Exception {
        String followingPayload = "{\"event\":\"community_post_exposure\",\"scene\":\"following\",\"device_id\":\"dev_dyn\"}";

        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(followingPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        assertThat(topicProducer.messagesFor(CollectorConstants.TOPIC_GENERAL)).hasSize(1);
        assertThat(topicProducer.messagesFor("community.track.dynamic")).isEmpty();

        long versionBeforeValid = dynamicConfigService.getVersion();
        publishDynamicProperties(Map.of(
                "echofeed.dcc.collector.routing.community_scenes[0]", "discover",
                "echofeed.dcc.collector.routing.community_scenes[1]", "following",
                "echofeed.dcc.collector.routing.topics.community", "community.track.dynamic",
                "echofeed.dcc.collector.frequency_guard.enforce", true,
                "echofeed.dcc.collector.frequency_guard.max_events_per_minute", 100,
                "echofeed.dcc.collector.frequency_guard.max_device_events_per_minute", 2
        ));
        assertThat(dynamicConfigService.getVersion()).isEqualTo(versionBeforeValid + 1);

        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(followingPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        assertThat(topicProducer.messagesFor("community.track.dynamic")).hasSize(1);

        // 发布非法动态配置，必须拒覆盖并保留旧快照
        long versionBeforeInvalid = dynamicConfigService.getVersion();
        publishDynamicProperties(Map.of(
                "echofeed.dcc.collector.routing.community_scenes[0]", "discover",
                "echofeed.dcc.collector.routing.topics.community", "broken.topic",
                "echofeed.dcc.collector.frequency_guard.enforce", true,
                "echofeed.dcc.collector.frequency_guard.max_events_per_minute", 0,
                "echofeed.dcc.collector.frequency_guard.max_device_events_per_minute", 0
        ));
        assertThat(dynamicConfigService.getVersion()).isEqualTo(versionBeforeInvalid);
        assertThat(dynamicConfigService.effectiveRouting().communityTopic()).isEqualTo("community.track.dynamic");

        mockMvc.perform(post("/api/v1/events/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(followingPayload))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value(CollectorErrorCode.ERR_RATE_LIMITED.getCode()));
    }

    @Test
    void shouldSupportOpenFeignRemoteVerifyWhenConfigured() {
        AccountFeignClient mockFeignClient = mock(AccountFeignClient.class);
        VerifyTokenResultDTO remoteResult = VerifyTokenResultDTO.builder()
                .userId(777888L)
                .username("remote_creator")
                .role("creator")
                .build();
        when(mockFeignClient.verifyToken("Bearer remote-token")).thenReturn(ApiResponse.ok(remoteResult));

        EventCollectorProperties props = new EventCollectorProperties();
        props.getAuth().setVerifyRemote(true);
        CollectorAuthManager remoteAuthManager = new CollectorAuthManager(jwtTokenVerifier, mockFeignClient, props);

        UserContext userContext = remoteAuthManager.verify("Bearer remote-token");
        assertThat(userContext.isAuthenticated()).isTrue();
        assertThat(userContext.getUserId()).isEqualTo(777888L);
        assertThat(userContext.getRole()).isEqualTo("creator");
    }

    @TestConfiguration
    static class TestBeans {

        @Bean
        @Primary
        InMemoryTopicProducer inMemoryTopicProducer() {
            return new InMemoryTopicProducer();
        }

        @Bean
        @Primary
        InMemoryFrequencyStore inMemoryFrequencyStore() {
            return new InMemoryFrequencyStore();
        }
    }

    static class InMemoryTopicProducer implements EventTopicProducer {
        private final Map<String, List<String>> byTopic = new ConcurrentHashMap<>();
        volatile boolean throwUnexpected = false;

        @Override
        public BatchPublishResult produceBatch(String topic, List<String> messages) {
            if (throwUnexpected) {
                throw new IllegalStateException("simulated unexpected producer failure");
            }
            if (messages == null || messages.isEmpty()) {
                return BatchPublishResult.EMPTY;
            }
            byTopic.computeIfAbsent(topic, k -> new CopyOnWriteArrayList<>()).addAll(messages);
            return new BatchPublishResult(messages.size(), messages.size(), 0, null);
        }

        List<String> messagesFor(String topic) {
            return byTopic.getOrDefault(topic, Collections.emptyList());
        }

        void reset() {
            byTopic.clear();
            throwUnexpected = false;
        }
    }

    static class InMemoryFrequencyStore implements FrequencyMonitoringStore {
        final List<List<FrequencyUpdate>> submissions = new CopyOnWriteArrayList<>();
        private final Map<String, Map<String, Long>> buckets = new ConcurrentHashMap<>();
        volatile boolean failReads = false;

        void reset() {
            submissions.clear();
            buckets.clear();
            failReads = false;
        }

        void seedRanking(String minute, FrequencyDimension dimension, List<FrequencyRankEntryVO> entries) {
            String key = keyFor(minute, dimension);
            Map<String, Long> map = buckets.computeIfAbsent(key, k -> new ConcurrentHashMap<>());
            for (FrequencyRankEntryVO e : entries) {
                map.put(e.id(), e.requestCount());
            }
        }

        @Override
        public void submit(List<FrequencyUpdate> updates) {
            submissions.add(List.copyOf(updates));
            for (FrequencyUpdate u : updates) {
                String key = (u.key() != null && !u.key().isBlank()) ? u.key() : keyFor(u.minute(), u.dimension());
                buckets.computeIfAbsent(key, k -> new ConcurrentHashMap<>())
                        .merge(u.member(), u.effectiveDelta(), Long::sum);
            }
        }

        @Override
        public FrequencyGuardDecision checkAndIncrement(List<FrequencyUpdate> updates, FrequencyGuardLimits limits) {
            boolean whitelisted = updates.stream().anyMatch(u ->
                    u.dimension() == FrequencyDimension.UID && limits.whitelistUids().contains(u.member()));
            FrequencyGuardDecision decision = FrequencyGuardDecision.allow();
            for (FrequencyUpdate u : updates) {
                String key = (u.key() != null && !u.key().isBlank()) ? u.key() : keyFor(u.minute(), u.dimension());
                long count = buckets.computeIfAbsent(key, k -> new ConcurrentHashMap<>())
                        .merge(u.member(), u.effectiveDelta(), Long::sum);
                if (whitelisted || !decision.allowed()) {
                    continue;
                }
                long limit = (u.dimension() == FrequencyDimension.UID)
                        ? limits.maxEventsPerMinute()
                        : limits.maxDeviceEventsPerMinute();
                if (limit > 0L && count > limit) {
                    decision = FrequencyGuardDecision.block(u.dimension(), u.member(), count, limit);
                }
            }
            return decision;
        }

        @Override
        public String keyFor(String minute, FrequencyDimension dimension) {
            return FrequencyTimeWindow.minuteKey(minute, dimension);
        }

        @Override
        public List<FrequencyRankEntryVO> top500(String minute, FrequencyDimension dimension) {
            if (failReads) {
                throw new FrequencyRankingUnavailableException("simulated redis outage");
            }
            Map<String, Long> map = buckets.get(keyFor(minute, dimension));
            if (map == null || map.isEmpty()) {
                return Collections.emptyList();
            }
            List<FrequencyRankEntryVO> list = new ArrayList<>(map.size());
            map.forEach((k, v) -> list.add(new FrequencyRankEntryVO(k, v)));
            list.sort(Comparator.comparingLong(FrequencyRankEntryVO::requestCount)
                    .reversed()
                    .thenComparing(FrequencyRankEntryVO::id, Comparator.reverseOrder()));
            return list;
        }
    }
}
