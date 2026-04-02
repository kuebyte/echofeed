package com.echofeed.pool;

import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.config.PoolAsyncConfiguration;
import com.echofeed.pool.config.PoolProperties;
import com.echofeed.pool.config.PoolRoleCondition;
import com.echofeed.pool.controller.HealthzController;
import com.echofeed.pool.controller.PoolQueryController;
import com.echofeed.pool.controller.PoolRecoveryController;
import com.echofeed.pool.interceptor.InternalTokenInterceptor;
import com.echofeed.pool.manager.ForwardIndexCacheManager;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.manager.PostHashMapper;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.UserBehaviorCacheManager;
import com.echofeed.pool.mapper.PostMapper;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.PostEventConsumer;
import com.echofeed.pool.mq.ReportEventConsumer;
import com.echofeed.pool.service.FeedQueryService;
import com.echofeed.pool.service.FeedRankService;
import com.echofeed.pool.service.FeedRankingEngine;
import com.echofeed.pool.service.PostEventProcessor;
import com.echofeed.pool.service.RecoveryService;
import com.echofeed.pool.service.ReportEventProcessor;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Profiles;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 验证 4 种 Spring Profile（all / api / event-consumer / report-consumer）下的 Bean 条件装配契约与多文档 Nacos 禁注册配置。
 */
class PoolProfileWiringTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(
                    StubServicesConfig.class,
                    HealthzController.class,
                    PoolQueryController.class,
                    PoolRecoveryController.class,
                    InternalTokenInterceptor.class,
                    FeedRankingEngine.class,
                    PostEventConsumer.class,
                    ReportEventConsumer.class
            );

    @Test
    void profileAllShouldWireApiAndBothConsumers() {
        contextRunner
                .withPropertyValues("spring.profiles.active=all")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(HealthzController.class);
                    assertThat(ctx).hasSingleBean(PoolQueryController.class);
                    assertThat(ctx).hasSingleBean(PoolRecoveryController.class);
                    assertThat(ctx).hasSingleBean(InternalTokenInterceptor.class);
                    assertThat(ctx).hasSingleBean(FeedRankingEngine.class);
                    assertThat(ctx).hasSingleBean(PostEventConsumer.class);
                    assertThat(ctx).hasSingleBean(ReportEventConsumer.class);
                });
    }

    @Test
    void profileApiShouldWireOnlyHttpApiAndDisableKafkaConsumers() {
        contextRunner
                .withPropertyValues("spring.profiles.active=api")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(HealthzController.class);
                    assertThat(ctx).hasSingleBean(PoolQueryController.class);
                    assertThat(ctx).hasSingleBean(PoolRecoveryController.class);
                    assertThat(ctx).hasSingleBean(InternalTokenInterceptor.class);
                    assertThat(ctx).hasSingleBean(FeedRankingEngine.class);
                    assertThat(ctx).doesNotHaveBean(PostEventConsumer.class);
                    assertThat(ctx).doesNotHaveBean(ReportEventConsumer.class);
                });
    }

    @Test
    void profileEventConsumerShouldWireOnlyPostEventConsumerAndHealthz() {
        contextRunner
                .withPropertyValues("spring.profiles.active=event-consumer")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(HealthzController.class);
                    assertThat(ctx).doesNotHaveBean(PoolQueryController.class);
                    assertThat(ctx).doesNotHaveBean(PoolRecoveryController.class);
                    assertThat(ctx).doesNotHaveBean(InternalTokenInterceptor.class);
                    assertThat(ctx).doesNotHaveBean(FeedRankingEngine.class);
                    assertThat(ctx).hasSingleBean(PostEventConsumer.class);
                    assertThat(ctx).doesNotHaveBean(ReportEventConsumer.class);
                });
    }

    @Test
    void profileReportConsumerShouldWireOnlyReportEventConsumerAndHealthz() {
        contextRunner
                .withPropertyValues("spring.profiles.active=report-consumer")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(HealthzController.class);
                    assertThat(ctx).doesNotHaveBean(PoolQueryController.class);
                    assertThat(ctx).doesNotHaveBean(PoolRecoveryController.class);
                    assertThat(ctx).doesNotHaveBean(InternalTokenInterceptor.class);
                    assertThat(ctx).doesNotHaveBean(FeedRankingEngine.class);
                    assertThat(ctx).doesNotHaveBean(PostEventConsumer.class);
                    assertThat(ctx).hasSingleBean(ReportEventConsumer.class);
                });
    }

    @Test
    void roleConditionShouldFallbackToActiveProfilePropertyWhenNoRoleProfileSet() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("test");
        env.setProperty("echofeed.pool.active-profile", "api");

        Set<PoolRole> roles = PoolRoleCondition.resolveEnabledRoles(env);
        assertThat(roles).containsExactly(PoolRole.API);
    }

    @Test
    void splitRedisManagersAndRecoveryServiceShouldInstantiateCleanlyInSpringContext() {
        new ApplicationContextRunner()
                .withUserConfiguration(
                        InvertedIndexCacheManager.class,
                        ForwardIndexCacheManager.class,
                        UserBehaviorCacheManager.class,
                        PostHashMapper.class,
                        PoolMetrics.class,
                        PoolAsyncConfiguration.class
                )
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(InvertedIndexCacheManager.class);
                    assertThat(ctx).hasSingleBean(ForwardIndexCacheManager.class);
                    assertThat(ctx).hasSingleBean(UserBehaviorCacheManager.class);
                    assertThat(ctx).hasSingleBean(PostHashMapper.class);
                    assertThat(ctx).hasSingleBean(PoolMetrics.class);
                    assertThat(ctx.getBean(InvertedIndexCacheManager.class).isAvailable()).isFalse();
                    assertThat(ctx.getBean(ForwardIndexCacheManager.class).isAvailable()).isFalse();
                    assertThat(ctx.getBean(UserBehaviorCacheManager.class).isAvailable()).isFalse();
                });

        // 验证 RecoveryService 在存在或缺失 RedissonClient 时均可通过 @Autowired 构造器正常装配
        new ApplicationContextRunner()
                .withUserConfiguration(RecoveryWiringStubConfig.class, PoolAsyncConfiguration.class, RecoveryService.class)
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(RecoveryService.class);
                });

        new ApplicationContextRunner()
                .withUserConfiguration(RecoveryWiringStubConfig.class, PoolAsyncConfiguration.class, RecoveryService.class)
                .withBean(RedissonClient.class, () -> mock(RedissonClient.class))
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(RecoveryService.class);
                });
    }

    @Test
    void applicationYamlShouldDisableNacosRegistrationOnlyForSplitConsumerProfiles() throws Exception {
        Resource appYaml = new ClassPathResource("application.yml");

        // all 与 api 模式需保持允许注册进 Nacos 服务列表
        for (String httpProfile : List.of("all", "api")) {
            StandardEnvironment env = loadMultiDocYamlForProfile(appYaml, httpProfile);
            assertThat(env.getProperty("spring.cloud.nacos.discovery.register-enabled", Boolean.class))
                    .as("profile=%s 不应关闭 Nacos 服务注册", httpProfile)
                    .isNotEqualTo(Boolean.FALSE);
            assertThat(env.getProperty("server.port", Integer.class)).isEqualTo(8083);
        }

        // event-consumer 与 report-consumer 拆跑模式必须关闭 Nacos 服务注册且保留 Nacos 配置中心启用
        StandardEnvironment eventEnv = loadMultiDocYamlForProfile(appYaml, "event-consumer");
        assertThat(eventEnv.getProperty("spring.cloud.nacos.discovery.register-enabled", Boolean.class))
                .isFalse();
        assertThat(eventEnv.getProperty("spring.cloud.nacos.config.enabled", Boolean.class))
                .isTrue();
        assertThat(eventEnv.getProperty("server.port", Integer.class)).isEqualTo(9084);
        assertThat(eventEnv.getProperty("management.server.port", Integer.class)).isEqualTo(9084);

        StandardEnvironment reportEnv = loadMultiDocYamlForProfile(appYaml, "report-consumer");
        assertThat(reportEnv.getProperty("spring.cloud.nacos.discovery.register-enabled", Boolean.class))
                .isFalse();
        assertThat(reportEnv.getProperty("spring.cloud.nacos.config.enabled", Boolean.class))
                .isTrue();
        assertThat(reportEnv.getProperty("server.port", Integer.class)).isEqualTo(9085);
        assertThat(reportEnv.getProperty("management.server.port", Integer.class)).isEqualTo(9085);
    }

    @Test
    void nacosCommunityPoolYamlsShouldBeValidMultiDocAndDisableConsumerRegistration() throws Exception {
        for (String envDir : List.of("local-java", "prod-java")) {
            Path yamlPath = resolveRepoFile("deploy/nacos/" + envDir + "/SERVICE_GROUP/community-pool.yaml");
            assertThat(Files.isRegularFile(yamlPath))
                    .as("Nacos 配置文件必须存在: %s", yamlPath)
                    .isTrue();

            Resource yamlResource = new FileSystemResource(yamlPath);
            for (String httpProfile : List.of("all", "api")) {
                StandardEnvironment env = loadMultiDocYamlForProfile(yamlResource, httpProfile);
                assertThat(env.getProperty("spring.cloud.nacos.discovery.register-enabled", Boolean.class))
                        .as("%s profile=%s 不应关闭服务注册", envDir, httpProfile)
                        .isNotEqualTo(Boolean.FALSE);
            }
            for (String consumerProfile : List.of("event-consumer", "report-consumer")) {
                StandardEnvironment env = loadMultiDocYamlForProfile(yamlResource, consumerProfile);
                assertThat(env.getProperty("spring.cloud.nacos.discovery.register-enabled", Boolean.class))
                        .as("%s profile=%s 必须关闭 Nacos 服务注册", envDir, consumerProfile)
                        .isFalse();
                assertThat(env.getProperty("spring.cloud.nacos.config.enabled", Boolean.class))
                        .as("%s profile=%s 必须保持 Nacos 配置拉取启用", envDir, consumerProfile)
                        .isTrue();
            }
        }
    }

    private static StandardEnvironment loadMultiDocYamlForProfile(Resource resource, String activeProfile) throws Exception {
        StandardEnvironment env = new StandardEnvironment();
        env.setActiveProfiles(activeProfile);
        List<PropertySource<?>> docs = new YamlPropertySourceLoader().load(resource.getFilename(), resource);
        assertThat(docs).isNotEmpty();
        for (PropertySource<?> doc : docs) {
            Object onProfile = doc.getProperty("spring.config.activate.on-profile");
            if (onProfile == null || env.acceptsProfiles(Profiles.of(onProfile.toString()))) {
                env.getPropertySources().addFirst(doc);
            }
        }
        return env;
    }

    private static Path resolveRepoFile(String relativePathFromRepoRoot) {
        Path cwd = Path.of("").toAbsolutePath().normalize();
        Path direct = cwd.resolve(relativePathFromRepoRoot);
        if (Files.exists(direct)) {
            return direct;
        }
        return cwd.resolve("../..").normalize().resolve(relativePathFromRepoRoot);
    }

    @Configuration
    static class RecoveryWiringStubConfig {
        @Bean
        InvertedIndexCacheManager invertedIndexCacheManager() {
            return mock(InvertedIndexCacheManager.class);
        }

        @Bean
        PostMapper postMapper() {
            return mock(PostMapper.class);
        }

        @Bean
        PostMetadataLoader postMetadataLoader() {
            return mock(PostMetadataLoader.class);
        }

        @Bean
        PostHashMapper postHashMapper() {
            return new PostHashMapper((com.fasterxml.jackson.databind.ObjectMapper) null);
        }
    }

    @Configuration
    static class StubServicesConfig {
        @Bean
        FeedQueryService feedQueryService() {
            return mock(FeedQueryService.class);
        }

        @Bean
        FeedRankService feedRankService() {
            return mock(FeedRankService.class);
        }

        @Bean
        RecoveryService recoveryService() {
            return mock(RecoveryService.class);
        }

        @Bean
        PostEventProcessor postEventProcessor() {
            return mock(PostEventProcessor.class);
        }

        @Bean
        ReportEventProcessor reportEventProcessor() {
            return mock(ReportEventProcessor.class);
        }

        @Bean
        PoolMetrics poolMetrics() {
            return mock(PoolMetrics.class);
        }

        @Bean
        InternalTokenValidator internalTokenValidator() {
            return new InternalTokenValidator("");
        }

        @Bean
        PoolProperties poolProperties() {
            return new PoolProperties();
        }
    }
}
