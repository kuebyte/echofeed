package com.echofeed.collector.config;

import com.echofeed.collector.constant.CollectorConstants;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ByteArrayResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 原生 Nacos 动态配置（{@code echofeed.dcc.collector}）热刷新保底与静态配置 JSR-303 校验单元测试。
 */
class DynamicCollectorConfigTest {

    private static final String TEST_SOURCE_NAME = "dcc-event-collector-test";

    @Test
    void shouldApplyFullAndPartialHotReloadViaEnvironmentChangeEvent() throws IOException {
        EventCollectorProperties staticProps = new EventCollectorProperties();
        StandardEnvironment environment = new StandardEnvironment();
        DynamicCollectorConfigService service = new DynamicCollectorConfigService(environment, staticProps, null);

        // 1. 初始默认配置校验
        DynamicCollectorConfig.EffectiveRouting initialRouting = service.effectiveRouting();
        assertThat(initialRouting.communityScenes()).containsExactly("discover", "featured");
        assertThat(initialRouting.communityTopic()).isEqualTo(CollectorConstants.TOPIC_COMMUNITY);
        assertThat(initialRouting.maxSendAttempts()).isEqualTo(3);
        assertThat(service.effectiveFrequencyGuard().enforce()).isFalse();
        assertThat(service.getVersion()).isEqualTo(0L);

        // 2. 模拟 Nacos 推送完整 dcc-event-collector.yaml（snake_case，验证松散绑定 + 热更新）
        Set<String> updatedKeys = replaceYamlPropertySource(environment, """
                echofeed:
                  dcc:
                    collector:
                      routing:
                        community_scenes:
                          - "discover"
                          - "featured"
                          - "following"
                        topics:
                          community: "community.track.v2"
                          duration: "track.page.duration.v2"
                          general: "track.general.v2"
                          user_profile: "track.user.profile.v2"
                        profile_types:
                          - "profile_set"
                          - "profile_unset"
                          - "profile_append"
                        max_send_attempts: 5
                      frequency_guard:
                        enforce: true
                        max_events_per_minute: 120
                        max_device_events_per_minute: 240
                        top_limit: 200
                        whitelist_uids:
                          - "100001"
                          - " 500001 "
                      auth_policy:
                        reject_invalid_token: true
                """);
        service.onApplicationEvent(new EnvironmentChangeEvent(updatedKeys));
        assertThat(service.getVersion()).isEqualTo(1L);
        assertThat(service.getLastUpdatedAt()).isNotNull();

        DynamicCollectorConfig.EffectiveRouting routing = service.effectiveRouting();
        assertThat(routing.communityScenes()).containsExactly("discover", "featured", "following");
        assertThat(routing.communityTopic()).isEqualTo("community.track.v2");
        assertThat(routing.durationTopic()).isEqualTo("track.page.duration.v2");
        assertThat(routing.generalTopic()).isEqualTo("track.general.v2");
        assertThat(routing.userProfileTopic()).isEqualTo("track.user.profile.v2");
        assertThat(routing.profileTypes()).containsExactly("profile_set", "profile_unset", "profile_append");
        assertThat(routing.maxSendAttempts()).isEqualTo(5);

        DynamicCollectorConfig.EffectiveFrequencyGuard guard = service.effectiveFrequencyGuard();
        assertThat(guard.enforce()).isTrue();
        assertThat(guard.maxEventsPerMinute()).isEqualTo(120L);
        assertThat(guard.maxDeviceEventsPerMinute()).isEqualTo(240L);
        assertThat(guard.topLimit()).isEqualTo(200);
        assertThat(guard.whitelistUids()).isEqualTo(List.of("100001", "500001"));
        assertThat(guard.isWhitelistedUid("500001")).isTrue();
        assertThat(service.effectiveRejectInvalidToken()).isTrue();

        // 3. 验证 kebab-case 与局部覆盖（未配置字段平滑回退静态默认值）
        Set<String> partialKeys = replaceYamlPropertySource(environment, """
                echofeed:
                  dcc:
                    collector:
                      routing:
                        community-scenes:
                          - "discover"
                          - "hot"
                      frequency-guard:
                        enforce: false
                        top-limit: 150
                """);
        service.onApplicationEvent(new EnvironmentChangeEvent(partialKeys));
        assertThat(service.getVersion()).isEqualTo(2L);

        DynamicCollectorConfig.EffectiveRouting partialRouting = service.effectiveRouting();
        assertThat(partialRouting.communityScenes()).containsExactly("discover", "hot");
        assertThat(partialRouting.communityTopic()).isEqualTo(CollectorConstants.TOPIC_COMMUNITY);
        assertThat(partialRouting.maxSendAttempts()).isEqualTo(CollectorConstants.DEFAULT_MAX_SEND_ATTEMPTS);

        DynamicCollectorConfig.EffectiveFrequencyGuard partialGuard = service.effectiveFrequencyGuard();
        assertThat(partialGuard.enforce()).isFalse();
        assertThat(partialGuard.maxEventsPerMinute()).isEqualTo(CollectorConstants.DEFAULT_MAX_EVENTS_PER_MINUTE);
        assertThat(partialGuard.maxDeviceEventsPerMinute()).isEqualTo(CollectorConstants.DEFAULT_MAX_DEVICE_EVENTS_PER_MINUTE);
        assertThat(partialGuard.topLimit()).isEqualTo(150);
    }

    @Test
    void shouldRejectInvalidDynamicConfigAndKeepPreviousSnapshot() throws IOException {
        EventCollectorProperties staticProps = new EventCollectorProperties();
        StandardEnvironment environment = new StandardEnvironment();
        DynamicCollectorConfigService service = new DynamicCollectorConfigService(environment, staticProps, null);

        // 先应用一份合法快照
        Set<String> validKeys = replaceYamlPropertySource(environment, """
                echofeed:
                  dcc:
                    collector:
                      routing:
                        community_scenes: ["discover", "featured", "hot"]
                        max_send_attempts: 4
                      frequency_guard:
                        enforce: true
                        max_events_per_minute: 150
                        max_device_events_per_minute: 300
                        top_limit: 250
                """);
        service.onApplicationEvent(new EnvironmentChangeEvent(validKeys));
        assertThat(service.getVersion()).isEqualTo(1L);

        // 1. 负数重试次数应被预校验拒绝，保留上一份合法快照
        Set<String> negRetryKeys = replaceYamlPropertySource(environment, """
                echofeed:
                  dcc:
                    collector:
                      routing:
                        community_scenes: ["broken"]
                        max_send_attempts: -1
                """);
        service.onApplicationEvent(new EnvironmentChangeEvent(negRetryKeys));
        assertSnapshotPreserved(service);

        // 2. 开启 enforce 且两项每分钟上限均为 0 应被 @AssertTrue 预校验拒绝
        Set<String> zeroLimitKeys = replaceYamlPropertySource(environment, """
                echofeed:
                  dcc:
                    collector:
                      frequency_guard:
                        enforce: true
                        max_events_per_minute: 0
                        max_device_events_per_minute: 0
                """);
        service.onApplicationEvent(new EnvironmentChangeEvent(zeroLimitKeys));
        assertSnapshotPreserved(service);

        // 3. 负数频控阈值与负数 top_limit 均应被拒绝
        Set<String> negFreqKeys = replaceYamlPropertySource(environment, """
                echofeed:
                  dcc:
                    collector:
                      frequency_guard:
                        max_events_per_minute: -10
                        top_limit: -5
                """);
        service.onApplicationEvent(new EnvironmentChangeEvent(negFreqKeys));
        assertSnapshotPreserved(service);

        // 4. 类型转换失败应被 Binder 拦截并保留旧快照
        Map<String, Object> badType = new LinkedHashMap<>();
        badType.put("echofeed.dcc.collector.routing.max_send_attempts", "not-a-number");
        Set<String> badTypeKeys = replaceMapPropertySource(environment, badType);
        service.onApplicationEvent(new EnvironmentChangeEvent(badTypeKeys));
        assertSnapshotPreserved(service);
    }

    @Test
    void shouldIgnoreUnrelatedEnvironmentChangesAndValidateStaticProperties() throws IOException {
        EventCollectorProperties staticProps = new EventCollectorProperties();

        // 1. 启动时若 Environment 已包含合法 echofeed.dcc.collector 配置，应立即生效
        StandardEnvironment validEnv = new StandardEnvironment();
        replaceYamlPropertySource(validEnv, """
                echofeed:
                  dcc:
                    collector:
                      routing:
                        community_scenes: ["discover", "startup_scene"]
                      frequency_guard:
                        enforce: true
                        max_events_per_minute: 99
                """);
        DynamicCollectorConfigService startupValidService = new DynamicCollectorConfigService(validEnv, staticProps, null);
        assertThat(startupValidService.getVersion()).isEqualTo(1L);
        assertThat(startupValidService.effectiveRouting().communityScenes())
                .containsExactly("discover", "startup_scene");

        // 2. 无关前缀变更应忽略
        startupValidService.onApplicationEvent(new EnvironmentChangeEvent(
                Set.of("logging.level.root", "echofeed.collector.auth.allow-anonymous")
        ));
        assertThat(startupValidService.getVersion()).isEqualTo(1L);

        // 3. 启动时若动态配置非法，应安全回退内置默认快照
        StandardEnvironment invalidEnv = new StandardEnvironment();
        replaceYamlPropertySource(invalidEnv, """
                echofeed:
                  dcc:
                    collector:
                      routing:
                        max_send_attempts: -3
                """);
        DynamicCollectorConfigService startupInvalidService = new DynamicCollectorConfigService(invalidEnv, staticProps, null);
        assertThat(startupInvalidService.getVersion()).isEqualTo(0L);

        // 4. 验证 EventCollectorProperties JSR-303 校验注解生效
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        assertThat(validator.validate(new EventCollectorProperties())).isEmpty();

        EventCollectorProperties invalidProps = new EventCollectorProperties();
        invalidProps.setMaxRequestBodyBytes(0);
        invalidProps.getKafka().setSendTimeoutMs(-100L);
        invalidProps.getMarkingFrequency().setQueueCapacity(-1);
        invalidProps.getMarkingFrequency().setKeyTtl(Duration.ZERO);
        Set<ConstraintViolation<EventCollectorProperties>> violations = validator.validate(invalidProps);
        assertThat(violations).hasSizeGreaterThanOrEqualTo(4);
    }

    private static void assertSnapshotPreserved(DynamicCollectorConfigService service) {
        assertThat(service.getVersion()).isEqualTo(1L);
        assertThat(service.effectiveRouting().communityScenes()).containsExactly("discover", "featured", "hot");
        assertThat(service.effectiveRouting().maxSendAttempts()).isEqualTo(4);
        assertThat(service.effectiveFrequencyGuard().enforce()).isTrue();
        assertThat(service.effectiveFrequencyGuard().maxEventsPerMinute()).isEqualTo(150L);
        assertThat(service.effectiveFrequencyGuard().maxDeviceEventsPerMinute()).isEqualTo(300L);
        assertThat(service.effectiveFrequencyGuard().topLimit()).isEqualTo(250);
    }

    private static Set<String> replaceYamlPropertySource(StandardEnvironment environment, String yaml) throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> loaded = loader.load(
                TEST_SOURCE_NAME,
                new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8))
        );
        Map<String, Object> merged = new LinkedHashMap<>();
        for (PropertySource<?> ps : loaded) {
            if (ps instanceof EnumerablePropertySource<?> enumerable) {
                for (String name : enumerable.getPropertyNames()) {
                    merged.put(name, enumerable.getProperty(name));
                }
            }
        }
        return replaceMapPropertySource(environment, merged);
    }

    private static Set<String> replaceMapPropertySource(StandardEnvironment environment, Map<String, Object> newProps) {
        MutablePropertySources sources = environment.getPropertySources();
        Set<String> changedKeys = new LinkedHashSet<>();
        PropertySource<?> existing = sources.get(TEST_SOURCE_NAME);
        if (existing instanceof EnumerablePropertySource<?> enumerable) {
            for (String key : enumerable.getPropertyNames()) {
                changedKeys.add(key);
            }
        }
        changedKeys.addAll(newProps.keySet());
        MapPropertySource replacement = new MapPropertySource(TEST_SOURCE_NAME, newProps);
        if (existing != null) {
            sources.replace(TEST_SOURCE_NAME, replacement);
        } else {
            sources.addFirst(replacement);
        }
        return changedKeys;
    }
}
