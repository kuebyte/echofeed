package com.echofeed.account.controller;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.BatchSpacesResponse;
import com.echofeed.api.account.dto.BatchUserSpacesResponse;
import com.echofeed.api.account.dto.BatchUsersResponse;
import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.UserSpacesResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import com.echofeed.account.entity.SpaceEntity;
import com.echofeed.account.enums.SpaceStatus;
import com.echofeed.account.enums.SpaceVisibility;
import com.echofeed.account.mapper.SpaceMapper;
import com.echofeed.account.support.InMemoryUserProfileCacheManager;
import com.echofeed.account.support.SequenceIdGenerator;
import com.echofeed.account.support.AccountTestConfig;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 全栈 HTTP 端到端集成测试：
 * 启动真实 Servlet 容器 + H2（PostgreSQL 模式）+ MyBatis-Plus（含分页插件与 AuditMetaObjectHandler）+ {@code base-security-starter}，
 * 校验外部接口、{@code account-api} 内部契约路由、过渡别名路径、64-bit StringID 协议及无自依赖上下文装配。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.cloud.nacos.config.enabled=false",
                "spring.cloud.nacos.discovery.enabled=false",
                "spring.config.import=",
                "springdoc.api-docs.enabled=true"
        }
)
@ActiveProfiles("test")
@Import(AccountTestConfig.class)
class AccountEndToEndIntegrationTest {

    private static final long BIG_DEFAULT_SPACE_ID = 9007199254740993L;
    private static final String INTERNAL_TOKEN = "test-internal-service-token";

    @LocalServerPort
    private int port;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SpaceMapper spaceMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InMemoryUserProfileCacheManager cacheManager;

    @Autowired
    private SequenceIdGenerator idGenerator;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM user_spaces");
        jdbcTemplate.execute("DELETE FROM users");
        jdbcTemplate.execute("DELETE FROM spaces");
        cacheManager.clear();
        idGenerator.reset(9007199254741000L);

        // createdAt / updatedAt 交由 base-mybatis-starter AuditMetaObjectHandler 自动填充
        SpaceEntity defaultSpace = SpaceEntity.builder()
                .id(BIG_DEFAULT_SPACE_ID)
                .name("公共广场")
                .slug("public-square")
                .description("默认公共讨论空间")
                .avatarUrl("")
                .visibility(SpaceVisibility.PUBLIC.getCode())
                .status(SpaceStatus.ACTIVE.getCode())
                .build();
        spaceMapper.insert(defaultSpace);
        assertThat(defaultSpace.getCreatedAt()).isNotNull();
        assertThat(defaultSpace.getUpdatedAt()).isNotNull();
    }

    @Test
    void shouldAssembleCommonInfrastructureWithoutSelfFeignOrRestClientBeans() {
        // 断言本服务内不存在指向自身的 FeignClient 或 RestClient Bean
        assertThat(applicationContext.getBeansOfType(AccountFeignClient.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(RestClient.class)).isEmpty();

        // 断言 base-security-starter 与 base-mybatis-starter 自动装配组件已就位
        assertThat(applicationContext.getBeansOfType(JwtTokenProvider.class)).hasSize(1);
        assertThat(applicationContext.getBeansOfType(JwtTokenVerifier.class)).hasSize(1);
        assertThat(applicationContext.getBeansOfType(InternalTokenValidator.class)).hasSize(1);
        assertThat(applicationContext.getBeansOfType(MybatisPlusInterceptor.class)).hasSize(1);
        assertThat(applicationContext.getBeansOfType(MetaObjectHandler.class)).hasSize(1);

        // 验证 SpringDoc OpenAPI 3 文档端点在 Spring Boot 3.5 下可正常生成
        ResponseEntity<String> openApiResp = restTemplate.getForEntity("http://127.0.0.1:" + port + "/v3/api-docs", String.class);
        assertThat(openApiResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(openApiResp.getBody()).contains("/api/v1/auth/register").contains("/internal/api/v1/user/getById");
    }

    @Test
    void shouldPassFullHttpLifecycleAndAccountApiContracts() throws Exception {
        String baseUrl = "http://127.0.0.1:" + port;

        // 1. /healthz
        ResponseEntity<String> health = restTemplate.getForEntity(baseUrl + "/healthz", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode healthJson = objectMapper.readTree(health.getBody());
        assertThat(healthJson.path("code").asInt()).isEqualTo(0);
        assertThat(healthJson.path("data").path("status").asText()).isEqualTo("ok");

        // 2. 注册用户并强校验超过 2^53-1 的 user_id 与 primary_space_id 均为 JSON String
        ResponseEntity<String> regResp = postJson(baseUrl + "/api/v1/auth/register", Map.of(
                "username", "e2e_alice",
                "email", "e2e_alice@example.com",
                "password", "Password123",
                "nickname", "E2E Alice"
        ), null);
        assertThat(regResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode regJson = objectMapper.readTree(regResp.getBody());
        assertThat(regJson.path("code").asInt()).isEqualTo(0);
        assertThat(regJson.path("data").path("user").path("user_id").isTextual()).isTrue();
        assertThat(regJson.path("data").path("user").path("primary_space_id").isTextual()).isTrue();
        assertThat(regJson.path("data").path("user").path("primary_space_id").asText())
                .isEqualTo("9007199254740993");

        long aliceId = Long.parseLong(regJson.path("data").path("user").path("user_id").asText());
        String aliceAccessToken = regJson.path("data").path("access_token").asText();
        String aliceRefreshToken = regJson.path("data").path("refresh_token").asText();

        // 3. GET/PUT /api/v1/users/me 与 GET /api/v1/users/{id}
        ResponseEntity<String> meResp = exchangeJson(baseUrl + "/api/v1/users/me", HttpMethod.GET, null, aliceAccessToken);
        assertThat(meResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> updResp = exchangeJson(baseUrl + "/api/v1/users/me", HttpMethod.PUT, Map.of(
                "nickname", "Alice Updated",
                "avatar_url", "https://cdn.example.com/u1.png",
                "bio", "updated bio"
        ), aliceAccessToken);
        assertThat(updResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(updResp.getBody()).path("data").path("nickname").asText())
                .isEqualTo("Alice Updated");

        ResponseEntity<String> pubUserResp = restTemplate.getForEntity(baseUrl + "/api/v1/users/" + aliceId, String.class);
        assertThat(pubUserResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode pubUserJson = objectMapper.readTree(pubUserResp.getBody()).path("data");
        assertThat(pubUserJson.path("nickname").asText()).isEqualTo("Alice Updated");
        assertThat(pubUserJson.has("email")).isFalse();

        // 4. 空间创建、分页列表（SpacePageResponse 契约）、更新、第二用户加入与退出
        ResponseEntity<String> createSpaceResp = exchangeJson(baseUrl + "/api/v1/spaces", HttpMethod.POST, Map.of(
                "name", "后端架构圈",
                "slug", "backend-arch",
                "description", "探讨分布式系统",
                "visibility", "public"
        ), aliceAccessToken);
        assertThat(createSpaceResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode createdSpaceNode = objectMapper.readTree(createSpaceResp.getBody()).path("data");
        assertThat(createdSpaceNode.path("space_id").isTextual()).isTrue();
        long newSpaceId = Long.parseLong(createdSpaceNode.path("space_id").asText());

        ResponseEntity<String> listSpaceResp = restTemplate.getForEntity(
                baseUrl + "/api/v1/spaces?page=1&page_size=10&keyword=arch", String.class);
        assertThat(listSpaceResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiResponse<SpacePageResponse> pageEnvelope = objectMapper.readValue(
                listSpaceResp.getBody(), new TypeReference<>() {});
        assertThat(pageEnvelope.isSuccess()).isTrue();
        assertThat(pageEnvelope.getData().getTotal()).isEqualTo(1L);
        assertThat(pageEnvelope.getData().getItems()).hasSize(1);
        assertThat(pageEnvelope.getData().getItems().getFirst().getSpaceId()).isEqualTo(newSpaceId);

        ResponseEntity<String> updateSpaceResp = exchangeJson(
                baseUrl + "/api/v1/spaces/" + newSpaceId,
                HttpMethod.PUT,
                Map.of("description", "更新后的空间描述"),
                aliceAccessToken
        );
        assertThat(updateSpaceResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> bobRegResp = postJson(baseUrl + "/api/v1/auth/register", Map.of(
                "username", "e2e_bob",
                "password", "Password123"
        ), null);
        JsonNode bobRegJson = objectMapper.readTree(bobRegResp.getBody()).path("data");
        long bobId = Long.parseLong(bobRegJson.path("user").path("user_id").asText());
        String bobToken = bobRegJson.path("access_token").asText();

        ResponseEntity<String> joinResp = exchangeJson(
                baseUrl + "/api/v1/spaces/" + newSpaceId + "/join", HttpMethod.POST, null, bobToken);
        assertThat(joinResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        // 5. 严格按 account-api AccountFeignClient 契约校验全部 7 个内部/实时验签接口
        ResponseEntity<String> verifyResp = exchangeJson(
                baseUrl + "/api/v1/user/verifyToken", HttpMethod.GET, null, aliceAccessToken);
        assertThat(verifyResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiResponse<VerifyTokenResultDTO> verified = objectMapper.readValue(
                verifyResp.getBody(), new TypeReference<>() {});
        assertThat(verified.getData().getUserId()).isEqualTo(aliceId);
        assertThat(verified.getData().getNickname()).isEqualTo("Alice Updated");
        assertThat(verified.getData().getPrimarySpaceId()).isEqualTo(BIG_DEFAULT_SPACE_ID);

        ResponseEntity<String> singleUserResp = exchangeInternal(
                baseUrl + "/internal/api/v1/user/getById?uid=" + aliceId, HttpMethod.GET, null, INTERNAL_TOKEN);
        assertThat(singleUserResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiResponse<UserInfoDTO> aliceInfo = objectMapper.readValue(
                singleUserResp.getBody(), new TypeReference<>() {});
        assertThat(aliceInfo.getData().getBio()).isEqualTo("updated bio");
        assertThat(aliceInfo.getData().getEmail()).isEqualTo("e2e_alice@example.com");

        ResponseEntity<String> batchUsersResp = exchangeInternal(
                baseUrl + "/internal/api/v1/user/batchGetByIds",
                HttpMethod.POST,
                Map.of("user_ids", List.of(Long.toString(aliceId), Long.toString(bobId))),
                INTERNAL_TOKEN
        );
        assertThat(batchUsersResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiResponse<BatchUsersResponse> batchUsers = objectMapper.readValue(
                batchUsersResp.getBody(), new TypeReference<>() {});
        assertThat(batchUsers.getData().getUsers()).extracting(UserInfoDTO::getUserId)
                .containsExactly(aliceId, bobId);

        ResponseEntity<String> bobSpacesResp = exchangeInternal(
                baseUrl + "/internal/api/v1/user/spaces?userId=" + bobId, HttpMethod.GET, null, INTERNAL_TOKEN);
        assertThat(bobSpacesResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiResponse<UserSpacesResponse> bobSpaces = objectMapper.readValue(
                bobSpacesResp.getBody(), new TypeReference<>() {});
        assertThat(bobSpaces.getData().getSpaces()).hasSize(2);

        ResponseEntity<String> batchUserSpacesResp = exchangeInternal(
                baseUrl + "/internal/api/v1/user/getSpacesByUserIds",
                HttpMethod.POST,
                Map.of("user_ids", List.of(Long.toString(aliceId), Long.toString(bobId))),
                INTERNAL_TOKEN
        );
        assertThat(batchUserSpacesResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiResponse<BatchUserSpacesResponse> batchUserSpaces = objectMapper.readValue(
                batchUserSpacesResp.getBody(), new TypeReference<>() {});
        assertThat(batchUserSpaces.getData().getUserSpaces().get(Long.toString(aliceId))).hasSize(2);
        assertThat(batchUserSpaces.getData().getUserSpaces().get(Long.toString(bobId))).hasSize(2);

        ResponseEntity<String> singleSpaceResp = exchangeInternal(
                baseUrl + "/internal/api/v1/space/getById?spaceId=" + newSpaceId, HttpMethod.GET, null, INTERNAL_TOKEN);
        assertThat(singleSpaceResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiResponse<SpaceInfoDTO> singleSpace = objectMapper.readValue(
                singleSpaceResp.getBody(), new TypeReference<>() {});
        assertThat(singleSpace.getData().getSlug()).isEqualTo("backend-arch");
        assertThat(singleSpace.getData().getDescription()).isEqualTo("更新后的空间描述");

        ResponseEntity<String> batchSpacesResp = exchangeInternal(
                baseUrl + "/internal/api/v1/space/batchGetByIds",
                HttpMethod.POST,
                Map.of("space_ids", List.of(Long.toString(BIG_DEFAULT_SPACE_ID), Long.toString(newSpaceId))),
                INTERNAL_TOKEN
        );
        assertThat(batchSpacesResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ApiResponse<BatchSpacesResponse> batchSpaces = objectMapper.readValue(
                batchSpacesResp.getBody(), new TypeReference<>() {});
        assertThat(batchSpaces.getData().getSpaces()).extracting(SpaceInfoDTO::getSpaceId)
                .containsExactly(BIG_DEFAULT_SPACE_ID, newSpaceId);

        // 错误 X-Internal-Token 必须被拒绝（401）
        ResponseEntity<String> badInternalResp = exchangeInternal(
                baseUrl + "/internal/api/v1/user/getById?uid=" + aliceId, HttpMethod.GET, null, "wrong-secret");
        assertThat(badInternalResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // 6. 退出空间后再次查询确认剩余 1 个默认空间
        ResponseEntity<String> leaveResp = exchangeJson(
                baseUrl + "/api/v1/spaces/" + newSpaceId + "/leave", HttpMethod.POST, null, bobToken);
        assertThat(leaveResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<String> bobSpacesAfterLeave = exchangeInternal(
                baseUrl + "/internal/api/v1/user/spaces?userId=" + bobId, HttpMethod.GET, null, INTERNAL_TOKEN);
        ApiResponse<UserSpacesResponse> remaining = objectMapper.readValue(
                bobSpacesAfterLeave.getBody(), new TypeReference<>() {});
        assertThat(remaining.getData().getSpaces()).hasSize(1);

        // 7. Refresh 轮换 + Logout 黑名单 + 校验新令牌依然可用
        ResponseEntity<String> refreshResp = postJson(baseUrl + "/api/v1/auth/refresh",
                Map.of("refresh_token", aliceRefreshToken), null);
        assertThat(refreshResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String newAccessToken = objectMapper.readTree(refreshResp.getBody()).path("data").path("access_token").asText();

        ResponseEntity<String> logoutResp = exchangeJson(
                baseUrl + "/api/v1/auth/logout", HttpMethod.POST, null, aliceAccessToken);
        assertThat(logoutResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> revokedVerifyResp = exchangeJson(
                baseUrl + "/api/v1/user/verifyToken", HttpMethod.GET, null, aliceAccessToken);
        assertThat(revokedVerifyResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> newVerifyResp = exchangeJson(
                baseUrl + "/api/v1/user/verifyToken", HttpMethod.GET, null, newAccessToken);
        assertThat(newVerifyResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(newVerifyResp.getBody()).path("data").path("user_id").asText())
                .isEqualTo(Long.toString(aliceId));

        // 8. 验证过渡期 /internal/v1/* 内部别名路径与 X-Internal-Token 访问 /api/v1/spaces/{id} 兼容
        ResponseEntity<String> restInternalUser = exchangeInternal(
                baseUrl + "/internal/v1/users/" + aliceId, HttpMethod.GET, null, INTERNAL_TOKEN);
        assertThat(restInternalUser.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(restInternalUser.getBody()).path("data").path("user_id").asText())
                .isEqualTo(Long.toString(aliceId));

        ResponseEntity<String> internalPublicSpace = exchangeInternal(
                baseUrl + "/api/v1/spaces/" + newSpaceId, HttpMethod.GET, null, INTERNAL_TOKEN);
        assertThat(internalPublicSpace.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private ResponseEntity<String> postJson(String url, Object body, String bearerToken) {
        return exchangeJson(url, HttpMethod.POST, body, bearerToken);
    }

    private ResponseEntity<String> exchangeJson(String url, HttpMethod method, Object body, String bearerToken) {
        HttpHeaders headers = new HttpHeaders();
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        if (bearerToken != null && !bearerToken.isBlank()) {
            headers.setBearerAuth(bearerToken);
        }
        return restTemplate.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<String> exchangeInternal(String url, HttpMethod method, Object body, String internalToken) {
        HttpHeaders headers = new HttpHeaders();
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        if (internalToken != null) {
            headers.set(SecurityHeaders.HEADER_INTERNAL_TOKEN, internalToken);
        }
        return restTemplate.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }
}
