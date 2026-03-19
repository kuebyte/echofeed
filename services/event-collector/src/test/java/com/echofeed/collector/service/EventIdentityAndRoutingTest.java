package com.echofeed.collector.service;

import com.echofeed.collector.config.DynamicCollectorConfigService;
import com.echofeed.collector.config.EventCollectorProperties;
import com.echofeed.collector.config.EventPayloadHttpMessageConverter;
import com.echofeed.collector.constant.CollectorConstants;
import com.echofeed.collector.manager.EventIdentitySanitizer;
import com.echofeed.collector.metrics.CollectorMetrics;
import com.echofeed.collector.mq.EventTopicProducer;
import com.echofeed.collector.mq.KafkaEventTopicProducer;
import io.github.kuebyte.base.security.context.UserContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 身份防伪造清洗、动态 Topic 路由热切换、64 位整型精度与 Kafka 批量并发异步投递单元测试。
 */
class EventIdentityAndRoutingTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EventPayloadHttpMessageConverter converter = new EventPayloadHttpMessageConverter(objectMapper);
    private final EventIdentitySanitizer sanitizer = new EventIdentitySanitizer();

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"type\":\"profile_set\"} | track.user.profile",
            "{\"type\":\"profile_unset\"} | track.user.profile",
            "{\"type\":\"profile_set\",\"scene\":\"discover\"} | track.user.profile",
            "{\"type\":\"profile_unset\",\"properties\":{\"scene\":\"featured\"}} | track.user.profile",
            "{\"event\":\"community_post_exposure\",\"scene\":\"discover\"} | community.track.events",
            "{\"event\":\"community_post_exposure\",\"properties\":{\"scene\":\"discover\"}} | community.track.events",
            "{\"event\":\"community_post_click\",\"scene\":\"featured\"} | community.track.events",
            "{\"event\":\"community_post_view\",\"properties\":{\"scene\":\"featured\"}} | community.track.events",
            "{\"event\":\"app_launch\",\"scene\":\"settings\"} | track.general.events",
            "{\"event\":\"button_click\"} | track.general.events",
            "{\"type\":\"track\",\"event\":\"profile_set\"} | track.general.events",
            "{\"type\":\"Profile_Set\"} | track.general.events",
            "{\"properties\":{\"type\":\"profile_unset\"}} | track.general.events",
            "{\"type\":{\"name\":\"profile_set\"}} | track.general.events",
            "null | track.general.events"
    })
    void shouldRouteEventsToExpectedTopics(String payload, String expectedTopic) {
        DynamicCollectorConfigService configService = newConfigService();
        EventCollectorService service = new EventCollectorService(
                null, sanitizer, objectMapper, new EventCollectorProperties(), configService, new CollectorMetrics(new SimpleMeterRegistry()));

        JsonNode event = converter.decodeSingle(payload.getBytes(StandardCharsets.UTF_8)).getPayload();
        String topic = service.resolveTopic(event, service.effectiveRouting());
        assertThat(topic).isEqualTo(expectedTopic);
    }

    @Test
    void shouldHotReloadCommunityScenesWithoutRestart() {
        StandardEnvironment environment = new StandardEnvironment();
        EventCollectorProperties staticProps = new EventCollectorProperties();
        DynamicCollectorConfigService configService = new DynamicCollectorConfigService(environment, staticProps, null);
        EventCollectorService service = new EventCollectorService(
                null, sanitizer, objectMapper, staticProps, configService, new CollectorMetrics(new SimpleMeterRegistry()));

        JsonNode followingEvent = converter.decodeSingle(
                "{\"event\":\"community_post_exposure\",\"properties\":{\"scene\":\"following\"}}"
                        .getBytes(StandardCharsets.UTF_8)
        ).getPayload();
        assertThat(service.resolveTopic(followingEvent, service.effectiveRouting()))
                .isEqualTo(CollectorConstants.TOPIC_GENERAL);

        // 通过原生 EnvironmentChangeEvent 热更新扩展 following 频道，立刻路由至 community.track.events
        environment.getPropertySources().addFirst(new MapPropertySource("dcc-routing-test", Map.of(
                "echofeed.dcc.collector.routing.community_scenes[0]", "discover",
                "echofeed.dcc.collector.routing.community_scenes[1]", "featured",
                "echofeed.dcc.collector.routing.community_scenes[2]", "following"
        )));
        configService.onApplicationEvent(new EnvironmentChangeEvent(Set.of(
                "echofeed.dcc.collector.routing.community_scenes[0]",
                "echofeed.dcc.collector.routing.community_scenes[1]",
                "echofeed.dcc.collector.routing.community_scenes[2]"
        )));
        assertThat(service.resolveTopic(followingEvent, service.effectiveRouting()))
                .isEqualTo(CollectorConstants.TOPIC_COMMUNITY);

        // 非法动态配置（max_send_attempts=-1）触发 EnvironmentChangeEvent 时拒覆盖并保留旧路由快照
        environment.getPropertySources().replace("dcc-routing-test", new MapPropertySource("dcc-routing-test", Map.of(
                "echofeed.dcc.collector.routing.community_scenes[0]", "discover",
                "echofeed.dcc.collector.routing.max_send_attempts", -1
        )));
        configService.onApplicationEvent(new EnvironmentChangeEvent(Set.of(
                "echofeed.dcc.collector.routing.community_scenes[0]",
                "echofeed.dcc.collector.routing.max_send_attempts"
        )));
        assertThat(service.resolveTopic(followingEvent, service.effectiveRouting()))
                .isEqualTo(CollectorConstants.TOPIC_COMMUNITY);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldPublishBatchConcurrentlyViaCompletableFutureAllOfAndRecordPartialFailureMetrics() {
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        List<CompletableFuture<SendResult<String, String>>> pendingFutures = new ArrayList<>();
        AtomicInteger submittedCount = new AtomicInteger(0);

        when(kafkaTemplate.send(anyString(), anyString())).thenAnswer(inv -> {
            int idx = submittedCount.incrementAndGet();
            CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
            pendingFutures.add(future);
            // 当且仅当整批 3 条全部并发提交后才同时完成，证明未发生逐条同步阻塞等待
            if (idx == 3) {
                pendingFutures.get(0).complete(mock(SendResult.class));
                pendingFutures.get(1).completeExceptionally(new RuntimeException("broker transient error"));
                pendingFutures.get(2).complete(mock(SendResult.class));
            }
            return future;
        });

        EventCollectorProperties props = new EventCollectorProperties();
        props.getKafka().setSendTimeoutMs(2_000L);
        KafkaEventTopicProducer producer = new KafkaEventTopicProducer(kafkaTemplate, props);

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        CollectorMetrics metrics = new CollectorMetrics(meterRegistry);
        EventCollectorService service = new EventCollectorService(
                producer, sanitizer, objectMapper, props, newConfigService(), metrics);

        List<JsonNode> events = converter.decodeBatch("""
                [
                  {"event":"community_post_exposure","scene":"discover","properties":{"post_id":9007199254740995}},
                  {"event":"community_post_click","scene":"discover"},
                  {"event":"community_post_view","scene":"featured"}
                ]
                """.getBytes(StandardCharsets.UTF_8)).getEvents();
        service.reportBatch(events);

        // 严格每条仅调用一次 send（无外层 12 次阻塞重试循环）
        verify(kafkaTemplate, times(3)).send(anyString(), anyString());
        assertThat(meterRegistry.get("collector_events_delivered_total")
                .tag("topic", CollectorConstants.TOPIC_COMMUNITY)
                .tag("result", "success").counter().count()).isEqualTo(2.0d);
        assertThat(meterRegistry.get("collector_events_delivered_total")
                .tag("topic", CollectorConstants.TOPIC_COMMUNITY)
                .tag("result", "failure").counter().count()).isEqualTo(1.0d);

        // 验证批次超时保护：永不完成的 Future 在 sendTimeoutMs 后自动按失败计入而不永久阻塞
        KafkaTemplate<String, String> slowTemplate = mock(KafkaTemplate.class);
        when(slowTemplate.send(anyString(), anyString())).thenReturn(new CompletableFuture<>());
        EventCollectorProperties shortTimeoutProps = new EventCollectorProperties();
        shortTimeoutProps.getKafka().setSendTimeoutMs(50L);
        KafkaEventTopicProducer timeoutProducer = new KafkaEventTopicProducer(slowTemplate, shortTimeoutProps);

        EventTopicProducer.BatchPublishResult timeoutResult = timeoutProducer.produceBatch(
                CollectorConstants.TOPIC_GENERAL, List.of("{\"event\":\"slow_1\"}", "{\"event\":\"slow_2\"}"));
        assertThat(timeoutResult.totalCount()).isEqualTo(2);
        assertThat(timeoutResult.successCount()).isZero();
        assertThat(timeoutResult.failureCount()).isEqualTo(2);
        assertThat(timeoutResult.allSucceeded()).isFalse();
    }

    @Test
    void shouldDeliverFourTopicsInOrderAndRouteDurationUnconditionally() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        CollectorMetrics metrics = new CollectorMetrics(meterRegistry);
        DynamicCollectorConfigService configService = newConfigService();

        List<ProducedRecord> batchRecords = new ArrayList<>();
        EventTopicProducer recordingProducer = (topic, messages) -> {
            for (String msg : messages) {
                batchRecords.add(new ProducedRecord(topic, msg));
            }
            return new EventTopicProducer.BatchPublishResult(messages.size(), messages.size(), 0, null);
        };

        EventCollectorService batchService = new EventCollectorService(
                recordingProducer, sanitizer, objectMapper, new EventCollectorProperties(), configService, metrics
        );
        List<JsonNode> mixed = converter.decodeBatch("""
                [
                  {"type":"profile_set","user_id":"100001"},
                  {"event":"community_post_click","scene":"discover","properties":{"post_id":9007199254740995}},
                  {"event":"app_launch","scene":"home"}
                ]
                """.getBytes(StandardCharsets.UTF_8)).getEvents();
        batchService.reportBatch(mixed);
        assertThat(batchRecords).extracting(ProducedRecord::topic).containsExactly(
                CollectorConstants.TOPIC_GENERAL,
                CollectorConstants.TOPIC_COMMUNITY,
                CollectorConstants.TOPIC_USER_PROFILE
        );
        assertThat(batchRecords.get(1).message()).contains("9007199254740995");

        // 页面停留时长批量接口强制投递至 track.page.duration（不按 type/scene 分流）
        List<ProducedRecord> durationRecords = new ArrayList<>();
        EventCollectorService durationService = new EventCollectorService(
                (topic, messages) -> {
                    for (String msg : messages) {
                        durationRecords.add(new ProducedRecord(topic, msg));
                    }
                    return new EventTopicProducer.BatchPublishResult(messages.size(), messages.size(), 0, null);
                },
                sanitizer, objectMapper, new EventCollectorProperties(), configService, metrics
        );
        List<JsonNode> durItems = converter.decodeBatch("""
                [
                  {"type":"profile_set","duration_sec":30},
                  {"scene":"discover","duration_sec":12}
                ]
                """.getBytes(StandardCharsets.UTF_8)).getEvents();
        durationService.reportDurationBatch(durItems);
        assertThat(durationRecords).extracting(ProducedRecord::topic).containsExactly(
                CollectorConstants.TOPIC_DURATION,
                CollectorConstants.TOPIC_DURATION
        );
    }

    @Test
    void shouldSanitizeAuthenticatedAndGuestIdentitiesStrictly() {
        UserContext authUser = UserContext.builder()
                .userId(100001L)
                .role("user")
                .authenticated(true)
                .build();

        JsonNode authEvent = converter.decodeSingle("""
                {
                  "event": "community_post_click",
                  "user_id": "999999",
                  "uid": "888888",
                  "login_id": "777777",
                  "device_id": "dev_abc123",
                  "properties": {
                    "uid": "666666",
                    "user_id": "555555",
                    "userId": "444444",
                    "post_id": 9007199254740995
                  }
                }
                """.getBytes(StandardCharsets.UTF_8)).getPayload();
        sanitizer.sanitize(authEvent, authUser);

        assertThat(authEvent.get("user_id").asText()).isEqualTo("100001");
        assertThat(authEvent.get("uid").asText()).isEqualTo("100001");
        assertThat(authEvent.get("login_id").asText()).isEqualTo("100001");
        assertThat(authEvent.has("userId")).isFalse();
        assertThat(authEvent.get("device_id").asText()).isEqualTo("dev_abc123");
        JsonNode authProps = authEvent.get("properties");
        assertThat(authProps.get("uid").asText()).isEqualTo("100001");
        assertThat(authProps.get("user_id").asText()).isEqualTo("100001");
        assertThat(authProps.get("userId").asText()).isEqualTo("100001");
        assertThat(authProps.get("post_id").asLong()).isEqualTo(9007199254740995L);

        // 游客：移除全部伪造 user_id/uid/userId/login_id 及纯正整数 distinct_id，保留 device_id 与 post_id
        JsonNode guestEvent = converter.decodeSingle("""
                {
                  "event": "community_post_exposure",
                  "user_id": "100001",
                  "uid": "100001",
                  "userId": "100001",
                  "login_id": "100001",
                  "distinct_id": "100001",
                  "device_id": "dev_guest_1",
                  "properties": {
                    "uid": "100001",
                    "user_id": "100001",
                    "userId": "100001",
                    "post_id": "9876543210123"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8)).getPayload();
        sanitizer.sanitize(guestEvent, UserContext.anonymous());

        for (String key : List.of("user_id", "uid", "userId", "login_id", "distinct_id")) {
            assertThat(guestEvent.has(key)).as("游客事件不应保留伪造字段 %s", key).isFalse();
        }
        JsonNode guestProps = guestEvent.get("properties");
        for (String key : List.of("uid", "user_id", "userId")) {
            assertThat(guestProps.has(key)).as("游客 properties 不应保留伪造字段 %s", key).isFalse();
        }
        assertThat(guestEvent.get("device_id").asText()).isEqualTo("dev_guest_1");
        assertThat(guestProps.get("post_id").asText()).isEqualTo("9876543210123");

        // 非数字 distinct_id（匿名设备标识）不应被误删
        JsonNode anonDistinct = converter.decodeSingle(
                "{\"distinct_id\":\"anon_dev_01\",\"device_id\":\"dev_guest_2\"}".getBytes(StandardCharsets.UTF_8)).getPayload();
        sanitizer.sanitize(anonDistinct, UserContext.anonymous());
        assertThat(anonDistinct.get("distinct_id").asText()).isEqualTo("anon_dev_01");
    }

    private static DynamicCollectorConfigService newConfigService() {
        return DynamicCollectorConfigService.withDefaults(new EventCollectorProperties());
    }

    private record ProducedRecord(String topic, String message) {
    }
}
