package com.echofeed.pool;

import com.echofeed.pool.config.PoolDynamicConfig;
import com.echofeed.pool.config.PoolDynamicConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 {@link PoolDynamicConfigService} 基于 Spring Boot {@code Binder} 宽松绑定、{@link Duration} 原生解析、
 * {@link EnvironmentChangeEvent} 安全热刷新及非法配置拒覆盖保护（保留上一有效快照）。
 */
class PoolDynamicConfigTest {

    private static final String TEST_SOURCE = "test-pool-dcc";

    @Test
    void shouldBindFullDccPoolYamlWithMixedNamingAndHotReloadViaEnvironmentChangeEvent() throws Exception {
        StandardEnvironment env = new StandardEnvironment();
        PoolDynamicConfigService service = PoolDynamicConfigService.fromEnvironment(env);
        assertThat(service.current()).isSameAs(service.get());
        assertThat(service.current().resolvePinDuration()).isEqualTo(Duration.ofHours(72));
        long initialVersion = service.getVersion();

        // 1. 合法 YAML：同时包含 camelCase（pinDuration/durationLockThreshold/controlTimeStart）与 snake_case
        String validYaml = """
                echofeed:
                  dcc:
                    pool:
                      post:
                        pinDuration: "48h"
                      community:
                        valid_scenes:
                          - "discover"
                          - "featured"
                          - "weekly"
                        durationLockThreshold: 2400
                        browse_duration_scenes:
                          - "featured"
                        sync_like_from_track_scenes:
                          - "featured"
                      ranking:
                        base: 60
                        pin_bonus: 250
                        recent_bonus: 120
                        no_click_exposure_threshold: 4
                        no_click_penalty: -90
                        read_penalty: -600
                        min_valid_view: 15
                        recent_boost_limit: 80
                        recent_boost_cap_hr: 24
                        long_term_boost_limit: 25
                        long_term_boundary_hr: 168
                        pin_effective_hr: 24
                      channel_control:
                        enabled: true
                        channels:
                          featured:
                            controlTimeStart: 480
                            controlTimeEnd: 1020
                """;
        replaceYamlSource(env, validYaml);
        service.onEnvironmentChange(new EnvironmentChangeEvent(Set.of(
                "echofeed.dcc.pool.post.pinDuration",
                "echofeed.dcc.pool.ranking.base"
        )));

        assertThat(service.getVersion()).isEqualTo(initialVersion + 1);
        PoolDynamicConfig cfg = service.current();
        assertThat(cfg.resolvePinDuration()).isEqualTo(Duration.ofHours(48));
        assertThat(cfg.resolveValidScenes()).containsExactly("discover", "featured", "weekly");
        assertThat(cfg.resolveDurationLockThreshold()).isEqualTo(2400L);
        assertThat(cfg.isBrowseDurationSceneEnabledOverride("featured")).isTrue();
        assertThat(cfg.isBrowseDurationSceneEnabledOverride("discover")).isFalse();
        assertThat(cfg.isSyncLikeFromTrackOverride("featured")).isTrue();

        PoolDynamicConfig.RankingDynamicConfig ranking = cfg.resolveRanking();
        assertThat(ranking.getBase()).isEqualTo(60);
        assertThat(ranking.getPinBonus()).isEqualTo(250);
        assertThat(ranking.getRecentBonus()).isEqualTo(120);
        assertThat(ranking.getNoClickExposureThreshold()).isEqualTo(4);
        assertThat(ranking.getNoClickPenalty()).isEqualTo(-90);
        assertThat(ranking.getReadPenalty()).isEqualTo(-600);
        assertThat(ranking.getMinValidView()).isEqualTo(15);
        assertThat(ranking.getRecentBoostLimit()).isEqualTo(80.0);
        assertThat(ranking.getLongTermBoostLimit()).isEqualTo(25.0);

        // 静默窗口 08:00(480) ~ 17:00(1020) 闭区间生效
        assertThat(cfg.isSceneBrowseInControlWindow("featured", 480)).isTrue();
        assertThat(cfg.isSceneBrowseInControlWindow("featured", 720)).isTrue();
        assertThat(cfg.isSceneBrowseInControlWindow("featured", 1020)).isTrue();
        assertThat(cfg.isSceneBrowseInControlWindow("featured", 1021)).isFalse();
        assertThat(cfg.isSceneBrowseInControlWindow("discover", 720)).isFalse();

        // 2. 非本前缀的环境变更事件应被忽略
        long versionAfterValid = service.getVersion();
        service.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("echofeed.dcc.gateway.community.default_scene")));
        assertThat(service.getVersion()).isEqualTo(versionAfterValid);

        // 3. 绑定类型非法（坏 Duration / 非数字）时拒绝覆盖并完整保留上一有效快照
        replaceYamlSource(env, """
                echofeed:
                  dcc:
                    pool:
                      post:
                        pinDuration: "not-a-duration"
                      ranking:
                        base: "broken"
                """);
        service.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("echofeed.dcc.pool.post.pinDuration")));
        assertThat(service.getVersion()).isEqualTo(versionAfterValid);
        assertThat(service.current().resolvePinDuration()).isEqualTo(Duration.ofHours(48));
        assertThat(service.current().resolveRanking().getBase()).isEqualTo(60);
        assertThat(service.current().resolveDurationLockThreshold()).isEqualTo(2400L);

        // 4. 约束非法（零/负时长、非正阈值、正向惩罚分）时预校验拦截并完整保留上一有效快照
        replaceYamlSource(env, """
                echofeed:
                  dcc:
                    pool:
                      post:
                        pinDuration: "0s"
                      community:
                        durationLockThreshold: 0
                      ranking:
                        base: -10
                        read_penalty: 100
                """);
        assertThat(service.refreshFromEnvironment()).isFalse();
        assertThat(service.getVersion()).isEqualTo(versionAfterValid);
        assertThat(service.current().resolvePinDuration()).isEqualTo(Duration.ofHours(48));
        assertThat(service.current().resolveRanking().getBase()).isEqualTo(60);
        assertThat(service.current().resolveRanking().getReadPenalty()).isEqualTo(-600);
        assertThat(service.current().resolveDurationLockThreshold()).isEqualTo(2400L);

        // 5. 支持标准 ISO-8601 Duration（如 PT36H）与 kebab-case 键名热刷新
        replaceYamlSource(env, """
                echofeed:
                  dcc:
                    pool:
                      post:
                        pin-duration: "PT36H"
                      community:
                        duration-lock-threshold: 1200
                """);
        service.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("echofeed.dcc.pool.post.pin-duration")));
        assertThat(service.getVersion()).isEqualTo(versionAfterValid + 1);
        assertThat(service.current().resolvePinDuration()).isEqualTo(Duration.ofHours(36));
        assertThat(service.current().resolveDurationLockThreshold()).isEqualTo(1200L);
    }

    @Test
    void springApplicationContextShouldDispatchEnvironmentChangeEventToPoolDynamicConfigService() {
        new ApplicationContextRunner()
                .withUserConfiguration(PoolDynamicConfigService.class)
                .withPropertyValues(
                        "echofeed.dcc.pool.post.pin-duration=24h",
                        "echofeed.dcc.pool.community.duration-lock-threshold=900"
                )
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    PoolDynamicConfigService service = ctx.getBean(PoolDynamicConfigService.class);
                    assertThat(service.current().resolvePinDuration()).isEqualTo(Duration.ofHours(24));
                    assertThat(service.current().resolveDurationLockThreshold()).isEqualTo(900L);

                    // 在运行中向容器 Environment 注入新配置并发布原生 EnvironmentChangeEvent
                    ConfigurableEnvironment env = ctx.getEnvironment();
                    replaceYamlSource(env, """
                            echofeed:
                              dcc:
                                pool:
                                  post:
                                    pinDuration: "96h"
                                  community:
                                    durationLockThreshold: 3600
                            """);
                    ctx.publishEvent(new EnvironmentChangeEvent(Set.of("echofeed.dcc.pool.post.pinDuration")));
                    assertThat(service.current().resolvePinDuration()).isEqualTo(Duration.ofHours(96));
                    assertThat(service.current().resolveDurationLockThreshold()).isEqualTo(3600L);

                    // 推送负时长触发 EnvironmentChangeEvent，容器仍健康且保留 96h / 3600s 快照
                    replaceYamlSource(env, """
                            echofeed:
                              dcc:
                                pool:
                                  post:
                                    pinDuration: "-5h"
                                  community:
                                    durationLockThreshold: -1
                            """);
                    ctx.publishEvent(new EnvironmentChangeEvent(Set.of("echofeed.dcc.pool.post.pinDuration")));
                    assertThat(service.current().resolvePinDuration()).isEqualTo(Duration.ofHours(96));
                    assertThat(service.current().resolveDurationLockThreshold()).isEqualTo(3600L);
                });
    }

    @Test
    void inMemoryUpdateSnapshotShouldRejectInvalidConfig() {
        MockEnvironment env = new MockEnvironment();
        PoolDynamicConfigService service = PoolDynamicConfigService.fromEnvironment(env);
        PoolDynamicConfig valid = PoolDynamicConfig.defaults();
        valid.getPost().setPinDuration(Duration.ofHours(12));
        assertThat(service.updateSnapshot(valid)).isTrue();
        assertThat(service.current().resolvePinDuration()).isEqualTo(Duration.ofHours(12));

        PoolDynamicConfig invalid = PoolDynamicConfig.defaults();
        invalid.getPost().setPinDuration(Duration.ZERO);
        assertThat(service.updateSnapshot(invalid)).isFalse();
        assertThat(service.current().resolvePinDuration()).isEqualTo(Duration.ofHours(12));
    }

    @Test
    void nacosDccPoolTemplatesShouldBindAndValidateCleanly() throws Exception {
        for (String envDir : List.of("local-java", "prod-java")) {
            Path yamlPath = resolveRepoFile("deploy/nacos/" + envDir + "/DYNAMIC_GROUP/dcc-community-pool.yaml");
            assertThat(Files.isRegularFile(yamlPath)).isTrue();

            StandardEnvironment env = new StandardEnvironment();
            List<PropertySource<?>> docs = new YamlPropertySourceLoader().load(
                    yamlPath.getFileName().toString(),
                    new FileSystemResource(yamlPath)
            );
            assertThat(docs).hasSize(1);
            env.getPropertySources().addFirst(docs.get(0));

            PoolDynamicConfigService service = PoolDynamicConfigService.fromEnvironment(env);
            assertThat(service.getVersion()).isEqualTo(1L);
            PoolDynamicConfig cfg = service.current();
            assertThat(cfg.resolvePinDuration()).isEqualTo(Duration.ofHours(72));
            assertThat(cfg.resolveValidScenes()).containsExactly("discover", "featured");
            assertThat(cfg.resolveDurationLockThreshold()).isEqualTo(1800L);
            assertThat(cfg.isBrowseDurationSceneEnabledOverride("featured")).isTrue();
            assertThat(cfg.resolveRanking().getPinBonus()).isEqualTo(200);
            assertThat(cfg.resolveRanking().getReadPenalty()).isEqualTo(-500);
            assertThat(cfg.isSceneBrowseInControlWindow("featured", 600)).isFalse();
        }
    }

    private static Path resolveRepoFile(String relativePathFromRepoRoot) {
        Path cwd = Path.of("").toAbsolutePath().normalize();
        Path direct = cwd.resolve(relativePathFromRepoRoot);
        if (Files.exists(direct)) {
            return direct;
        }
        return cwd.resolve("../..").normalize().resolve(relativePathFromRepoRoot);
    }

    private static void replaceYamlSource(ConfigurableEnvironment env, String yamlContent) {
        try {
            List<PropertySource<?>> loaded = new YamlPropertySourceLoader().load(
                    TEST_SOURCE,
                    new ByteArrayResource(yamlContent.getBytes(StandardCharsets.UTF_8))
            );
            assertThat(loaded).hasSize(1);
            PropertySource<?> source = loaded.get(0);
            if (env.getPropertySources().contains(TEST_SOURCE)) {
                env.getPropertySources().replace(TEST_SOURCE, source);
            } else {
                env.getPropertySources().addFirst(source);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("加载测试动态配置 YAML 失败", ex);
        }
    }
}
