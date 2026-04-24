package com.echofeed.post.config;

import com.echofeed.post.common.FlexibleTimeParser;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ByteArrayResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link DynamicPostConfigService} 原生 Spring Cloud {@link EnvironmentChangeEvent} 热刷新、
 * {@code Binder} 宽松绑定、预校验拒覆盖与原子快照保护单元测试。
 */
class DynamicPostConfigServiceTest {

    private static final String SOURCE_NAME = "dcc-community-post.yaml";

    @Test
    void shouldExposeSafeDefaultsWithoutEnvironment() {
        CommunityPostProperties staticProps = new CommunityPostProperties();
        DynamicPostConfigService service = new DynamicPostConfigService(staticProps);

        assertEquals(0L, service.getVersion());
        assertNull(service.getLastUpdatedAt());
        assertSame(service.current(), service.snapshot());
        assertEquals(Duration.ofHours(72), service.getPinDuration());
        assertEquals("local", service.getCommentAuditProvider());
        assertTrue(service.isLocalAuditDefaultAllow());
        assertTrue(service.getLocalAuditBlockedWords().isEmpty());
        assertEquals(10, service.getCreateCommentRateLimitPerMinute());
        assertEquals(120, service.getLikeCommentRateLimitPerMinute());
        assertEquals(60, service.getLikePostRateLimitPerMinute());
        assertTrue(service.isScheduledPublishEnabled());
        assertEquals(Duration.ofSeconds(5), service.getScheduledPublishScanInterval());

        DynamicPostConfig.SceneCommentConfig discover = service.getSceneCommentConfig("discover");
        DynamicPostConfig.SceneCommentConfig featured = service.getSceneCommentConfig("featured");
        assertTrue(discover.getEnabled());
        assertTrue(discover.getSubmitEnabled());
        assertEquals("v1", discover.getPolicyVersion());
        assertEquals(List.of("清风", "微光", "晨露", "松影"), discover.getAnonymousIdentity().getAtmosphereWords());
        assertTrue(featured.getEnabled());
    }

    @Test
    void shouldBindYamlWithRelaxedNamingAndHotRefreshOnEnvironmentChangeEvent() throws IOException {
        StandardEnvironment env = new StandardEnvironment();
        loadYamlIntoEnvironment(env, """
                echofeed:
                  dcc:
                    post:
                      post:
                        pinDuration: "2m"
                      comment_audit:
                        provider: "local"
                        default_allow: true
                        blocked_words:
                          - "敏感词A"
                      rate_limit:
                        create_comment_per_user_per_minute: 18
                        like_comment_per_user_per_minute: 180
                        like_post_per_user_per_minute: 90
                      scheduled_publish:
                        enabled: true
                        scan_interval: "12s"
                      community_comments:
                        scenes:
                          discover:
                            enabled: true
                            submit_enabled: false
                            policy_version: "v2"
                            anonymous_identity:
                              atmosphere_words:
                                - "春风"
                """);

        DynamicPostConfigService service = new DynamicPostConfigService(new CommunityPostProperties(), env);
        assertEquals(1L, service.getVersion());
        assertNotNull(service.getLastUpdatedAt());
        assertEquals(Duration.ofMinutes(2), service.getPinDuration());
        assertEquals("local", service.getCommentAuditProvider());
        assertEquals(List.of("敏感词A"), service.getLocalAuditBlockedWords());
        assertEquals(18, service.getCreateCommentRateLimitPerMinute());
        assertEquals(180, service.getLikeCommentRateLimitPerMinute());
        assertEquals(90, service.getLikePostRateLimitPerMinute());
        assertTrue(service.isScheduledPublishEnabled());
        assertEquals(Duration.ofSeconds(12), service.getScheduledPublishScanInterval());

        // 部分覆盖 discover 时，featured 场景仍保留默认配置
        DynamicPostConfig.SceneCommentConfig discover = service.getSceneCommentConfig("discover");
        assertTrue(discover.getEnabled());
        assertFalse(discover.getSubmitEnabled());
        assertEquals("v2", discover.getPolicyVersion());
        assertEquals(List.of("春风"), discover.getAnonymousIdentity().getAtmosphereWords());
        assertTrue(service.getSceneCommentConfig("featured").getEnabled());

        // 不相关配置键变更不触发刷新
        service.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("logging.level.root", "echofeed.post.dashboard.max-page-size")));
        assertEquals(1L, service.getVersion());

        // 热推送 kebab-case 新配置并通过 EnvironmentChangeEvent 原子切换
        loadYamlIntoEnvironment(env, """
                echofeed:
                  dcc:
                    post:
                      post:
                        pin-duration: "48h"
                      comment-audit:
                        provider: "http"
                        default-allow: false
                        blocked-words:
                          - "词1"
                          - "词2"
                      rate-limit:
                        create-comment-per-user-per-minute: 25
                        like-comment-per-user-per-minute: 240
                        like-post-per-user-per-minute: 100
                      scheduled-publish:
                        enabled: false
                        scan-interval: "PT30S"
                      community-comments:
                        scenes:
                          featured:
                            enabled: false
                            submit-enabled: false
                            policy-version: "v3"
                """);
        service.onEnvironmentChange(new EnvironmentChangeEvent(Set.of(
                "echofeed.dcc.post.post.pin-duration",
                "echofeed.dcc.post.comment-audit.provider",
                "echofeed.dcc.post.scheduled-publish.enabled"
        )));

        assertEquals(2L, service.getVersion());
        assertEquals(Duration.ofHours(48), service.getPinDuration());
        assertEquals("http", service.getCommentAuditProvider());
        assertFalse(service.isLocalAuditDefaultAllow());
        assertEquals(List.of("词1", "词2"), service.getLocalAuditBlockedWords());
        assertEquals(25, service.getCreateCommentRateLimitPerMinute());
        assertEquals(240, service.getLikeCommentRateLimitPerMinute());
        assertEquals(100, service.getLikePostRateLimitPerMinute());
        assertFalse(service.isScheduledPublishEnabled());
        assertEquals(Duration.ofSeconds(30), service.getScheduledPublishScanInterval());
        assertFalse(service.getSceneCommentConfig("featured").getEnabled());
        assertEquals("v3", service.getSceneCommentConfig("featured").getPolicyVersion());
        // 未显式配置的 discover 恢复默认开启
        assertTrue(service.getSceneCommentConfig("discover").getEnabled());
    }

    @Test
    void shouldRejectInvalidDynamicConfigsAndPreservePreviousValidSnapshot() throws IOException {
        StandardEnvironment env = new StandardEnvironment();
        loadYamlIntoEnvironment(env, """
                echofeed:
                  dcc:
                    post:
                      post:
                        pin-duration: "12h"
                      comment-audit:
                        provider: "local"
                        default-allow: true
                        blocked-words:
                          - "保留敏感词"
                      rate-limit:
                        create-comment-per-user-per-minute: 30
                        like-comment-per-user-per-minute: 150
                        like-post-per-user-per-minute: 75
                      scheduled-publish:
                        enabled: true
                        scan-interval: "8s"
                """);

        DynamicPostConfigService service = new DynamicPostConfigService(new CommunityPostProperties(), env);
        DynamicPostConfig validSnapshot = service.current();
        assertEquals(1L, service.getVersion());
        assertEquals(Duration.ofHours(12), service.getPinDuration());

        // 1. 非法 Duration 字符串 -> 绑定异常被捕获，保留旧快照
        loadYamlIntoEnvironment(env, """
                echofeed:
                  dcc:
                    post:
                      post:
                        pin-duration: "not-a-duration"
                """);
        service.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("echofeed.dcc.post.post.pin-duration")));
        assertEquals(1L, service.getVersion());
        assertSame(validSnapshot, service.current());
        assertEquals(Duration.ofHours(12), service.getPinDuration());

        // 2. 非正数 Duration（0s / -5s）-> Jakarta 校验拒绝覆盖，保留旧快照
        loadYamlIntoEnvironment(env, """
                echofeed:
                  dcc:
                    post:
                      post:
                        pin-duration: "0s"
                      scheduled-publish:
                        scan-interval: "-5s"
                """);
        assertFalse(service.refreshFromEnvironment());
        assertEquals(1L, service.getVersion());
        assertSame(validSnapshot, service.current());
        assertEquals(Duration.ofSeconds(8), service.getScheduledPublishScanInterval());

        // 3. 非法限流阈值（<= 0）-> 拒绝覆盖，保留旧快照
        loadYamlIntoEnvironment(env, """
                echofeed:
                  dcc:
                    post:
                      rate-limit:
                        create-comment-per-user-per-minute: 0
                """);
        service.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("echofeed.dcc.post.rate-limit.create-comment-per-user-per-minute")));
        assertEquals(1L, service.getVersion());
        assertEquals(30, service.getCreateCommentRateLimitPerMinute());
        assertEquals(List.of("保留敏感词"), service.getLocalAuditBlockedWords());

        // 4. 非法审核提供方（非 local/http）-> 拒绝覆盖，保留旧快照
        loadYamlIntoEnvironment(env, """
                echofeed:
                  dcc:
                    post:
                      comment-audit:
                        provider: "invalid-provider"
                """);
        assertFalse(service.refreshFromEnvironment());
        assertEquals(1L, service.getVersion());
        assertEquals("local", service.getCommentAuditProvider());

        // 5. 空白场景策略版本 -> 拒绝覆盖，保留旧快照
        loadYamlIntoEnvironment(env, """
                echofeed:
                  dcc:
                    post:
                      community-comments:
                        scenes:
                          discover:
                            policy-version: "   "
                """);
        assertFalse(service.refreshFromEnvironment());
        assertEquals(1L, service.getVersion());
        assertSame(validSnapshot, service.current());

        // 6. 随后推送合法配置仍可正常热刷新
        loadYamlIntoEnvironment(env, """
                echofeed:
                  dcc:
                    post:
                      post:
                        pin-duration: "6h"
                """);
        service.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("echofeed.dcc.post.post.pin-duration")));
        assertEquals(2L, service.getVersion());
        assertEquals(Duration.ofHours(6), service.getPinDuration());
    }

    @Test
    void shouldSupportFlatPinDurationAndSpringContextEventDispatch() {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        StandardEnvironment env = (StandardEnvironment) context.getEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, Map.of(
                "echofeed.dcc.post.pin-duration", "90m",
                "echofeed.dcc.post.rate-limit.like-post-per-user-per-minute", "88"
        )));
        context.register(CommunityPostProperties.class, DynamicPostConfigService.class);
        context.refresh();

        try {
            DynamicPostConfigService service = context.getBean(DynamicPostConfigService.class);
            assertEquals(1L, service.getVersion());
            assertEquals(Duration.ofMinutes(90), service.getPinDuration());
            assertEquals(88, service.getLikePostRateLimitPerMinute());

            // 模拟 Spring Cloud ContextRefresher 发布 EnvironmentChangeEvent
            env.getPropertySources().replace(SOURCE_NAME, new MapPropertySource(SOURCE_NAME, Map.of(
                    "echofeed.dcc.post.pin-duration", "15m",
                    "echofeed.dcc.post.rate-limit.like-post-per-user-per-minute", "120"
            )));
            context.publishEvent(new EnvironmentChangeEvent(context, Set.of(
                    "echofeed.dcc.post.pin-duration",
                    "echofeed.dcc.post.rate-limit.like-post-per-user-per-minute"
            )));

            assertEquals(2L, service.getVersion());
            assertEquals(Duration.ofMinutes(15), service.getPinDuration());
            assertEquals(120, service.getLikePostRateLimitPerMinute());

            // 非法顶层 pin-duration 被拒，旧快照不受影响
            env.getPropertySources().replace(SOURCE_NAME, new MapPropertySource(SOURCE_NAME, Map.of(
                    "echofeed.dcc.post.pin-duration", "-10m"
            )));
            context.publishEvent(new EnvironmentChangeEvent(context, Set.of("echofeed.dcc.post.pin-duration")));
            assertEquals(2L, service.getVersion());
            assertEquals(Duration.ofMinutes(15), service.getPinDuration());
        } finally {
            context.close();
        }
    }

    @Test
    void shouldParseStandardDurationsViaSpringDurationStyleInFlexibleTimeParser() {
        assertEquals(Duration.ofHours(72), FlexibleTimeParser.parseDuration("72h"));
        assertEquals(Duration.ofSeconds(5), FlexibleTimeParser.parseDuration("5s"));
        assertEquals(Duration.ofMillis(500), FlexibleTimeParser.parseDuration("500ms"));
        assertEquals(Duration.ofMinutes(2), FlexibleTimeParser.parseDuration("PT2M"));
        assertNull(FlexibleTimeParser.parseDuration(""));
        assertNull(FlexibleTimeParser.parseDuration("invalid-duration"));
    }

    private static void loadYamlIntoEnvironment(StandardEnvironment env, String yaml) throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> loaded = loader.load(
                SOURCE_NAME,
                new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8))
        );
        CompositePropertySource composite = new CompositePropertySource(SOURCE_NAME);
        for (PropertySource<?> ps : loaded) {
            composite.addPropertySource(ps);
        }
        if (env.getPropertySources().contains(SOURCE_NAME)) {
            env.getPropertySources().replace(SOURCE_NAME, composite);
        } else {
            env.getPropertySources().addFirst(composite);
        }
    }
}
