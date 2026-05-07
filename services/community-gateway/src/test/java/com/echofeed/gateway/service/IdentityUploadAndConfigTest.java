package com.echofeed.gateway.service;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.api.account.dto.UserSpacesResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import io.github.kuebyte.base.redis.RateLimitResult;
import io.github.kuebyte.base.redis.RedisRateLimiter;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.storage.S3ObjectStorageClient;
import io.github.kuebyte.base.storage.StorageProperties;
import com.echofeed.gateway.config.DynamicGatewayConfig;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.config.GatewayProperties;
import com.echofeed.gateway.dto.UploadPresignReqDTO;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.manager.LikeRateLimitManager;
import com.echofeed.gateway.manager.AccountManager;
import com.echofeed.gateway.metrics.GatewayMetrics;
import com.echofeed.gateway.vo.UploadPresignVO;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 身份验签降级、空间 Caffeine TTL 缓存、MinIO/S3 双 Endpoint 离线预签名、动态配置热更新与点赞限流单元测试。
 */
class IdentityUploadAndConfigTest {

    private static final String JWT_SECRET = "dev-only-change-me-jwt-secret-32chars";
    private static final String JWT_ISSUER = "echofeed-account";

    @Test
    void accountManagerPrefersRemoteFallsBackOnlyOn5xxAndCachesUserSpaces() {
        AccountFeignClient ucFeign = Mockito.mock(AccountFeignClient.class);
        JwtTokenProvider jwtProvider = new JwtTokenProvider(JWT_SECRET, JWT_ISSUER, Duration.ofHours(1), Duration.ofDays(7));
        JwtTokenVerifier jwtVerifier = new JwtTokenVerifier(JWT_SECRET, JWT_ISSUER);
        GatewayProperties props = new GatewayProperties();
        props.getAuth().setVerifyRemote(false);
        GatewayDynamicConfigService dynamicCfg = GatewayDynamicConfigService.inMemory(DynamicGatewayConfig.defaults());

        Instant[] nowRef = {Instant.parse("2026-04-15T10:00:00Z")};
        Clock mutableClock = mutableClock(nowRef);

        String token = jwtProvider.signAccessToken(9007199254740993L, 100L, "alice", "creator", Duration.ofHours(1));
        AccountManager manager = new AccountManager(ucFeign, jwtVerifier, props, dynamicCfg, mutableClock);

        // 1. 远端成功且优先透传 X-Space-Id
        VerifyTokenResultDTO remoteOk = VerifyTokenResultDTO.builder()
                .userId(9007199254740993L)
                .username("alice")
                .role("creator")
                .primarySpaceId(100L)
                .build();
        when(ucFeign.verifyToken(anyString())).thenReturn(ApiResponse.ok(remoteOk));

        UserContext okCtx = manager.verifyToken("Bearer " + token, 200L);
        assertThat(okCtx.isAuthenticated()).isTrue();
        assertThat(okCtx.getUserId()).isEqualTo(9007199254740993L);
        assertThat(okCtx.getSpaceId()).isEqualTo(200L);
        assertThat(okCtx.getRole()).isEqualTo("creator");

        // 2. 远端明确返回 401（如黑名单撤销）时严禁本地降级放行
        Mockito.doThrow(new FeignDownstreamException("verifyToken", 401, 401, 401, "token revoked", "unauthorized"))
                .when(ucFeign).verifyToken(anyString());
        assertThatThrownBy(() -> manager.verifyToken("Bearer " + token, 0L))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(GatewayErrorCode.UNAUTHORIZED));

        // 3. 远端 503 且 verifyRemote=false 时降级本地 HS256 验签
        Mockito.doThrow(new FeignDownstreamException("verifyToken", 503, 503, 503, "service unavailable", "upstream_unavailable"))
                .when(ucFeign).verifyToken(anyString());
        UserContext fallbackCtx = manager.verifyToken("Bearer " + token, 300L);
        assertThat(fallbackCtx.isAuthenticated()).isTrue();
        assertThat(fallbackCtx.getUserId()).isEqualTo(9007199254740993L);
        assertThat(fallbackCtx.getSpaceId()).isEqualTo(300L);

        // 4. 开启强远端校验 verifyRemote=true 时不再本地降级
        props.getAuth().setVerifyRemote(true);
        assertThatThrownBy(() -> manager.verifyToken("Bearer " + token, 300L))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(GatewayErrorCode.IDENTITY_UNAVAILABLE));

        // 5. Caffeine 空间列表 TTL 缓存生效，过期后自动重新回源
        when(ucFeign.getUserSpaces(42L)).thenReturn(ApiResponse.ok(UserSpacesResponse.builder()
                .userId(42L)
                .spaces(List.of(UserSpaceMembershipDTO.builder().spaceId(101L).build()))
                .build()));
        assertThat(manager.getUserSpaceIds(42L)).containsExactly(101L);
        assertThat(manager.getUserSpaceIds(42L)).containsExactly(101L);
        verify(ucFeign, times(1)).getUserSpaces(42L);

        nowRef[0] = nowRef[0].plusSeconds(65);
        assertThat(manager.getUserSpaceIds(42L)).containsExactly(101L);
        verify(ucFeign, times(2)).getUserSpaces(42L);
    }

    @Test
    void uploadServiceGeneratesOfflineMinioPresignedUrlAndValidatesConstraints() {
        StorageProperties sp = new StorageProperties();
        sp.setEnabled(true);
        sp.setProvider("s3");
        sp.setInternalEndpoint("http://127.0.0.1:9000");
        sp.setPublicEndpoint("http://127.0.0.1:9000");
        sp.setPublicBaseUrl("http://127.0.0.1:9000/community-media");
        sp.setBucket("community-media");
        sp.setRegion("us-east-1");
        sp.setAccessKey("minioadmin");
        sp.setSecretKey("dev-only-change-me");
        sp.setPathStyleAccess(true);
        sp.setPresignTtlSeconds(900L);
        sp.setMaxFileSize(10 * 1024 * 1024L);
        sp.setAllowedContentTypes(List.of("image/jpeg", "image/png", "video/mp4"));

        Clock fixedClock = Clock.fixed(Instant.parse("2026-04-15T08:00:00Z"), ZoneId.of("Asia/Shanghai"));
        GatewayDynamicConfigService dynamicCfg = GatewayDynamicConfigService.inMemory(DynamicGatewayConfig.defaults());

        try (S3ObjectStorageClient s3Client = new S3ObjectStorageClient(sp)) {
            UploadService uploadService = new UploadService(s3Client, sp, dynamicCfg, GatewayMetrics.noop(), fixedClock);

            UploadPresignVO res = uploadService.generatePresignedUrl(UploadPresignReqDTO.builder()
                    .businessType("community_post")
                    .fileName("photo.jpeg")
                    .contentType("image/jpeg")
                    .fileSize(204800L)
                    .build());
            assertThat(res.method()).isEqualTo("PUT");
            assertThat(res.objectKey()).startsWith("community/post/20260415/").endsWith(".jpg");
            assertThat(res.uploadUrl()).startsWith("http://127.0.0.1:9000/community-media/community/post/20260415/");
            assertThat(res.uploadUrl()).contains("X-Amz-Signature=");
            assertThat(res.publicUrl()).isEqualTo("http://127.0.0.1:9000/community-media/" + res.objectKey());
            assertThat(res.headers()).containsEntry("Content-Type", "image/jpeg");
            assertThat(res.expireAt()).isGreaterThan(0L);

            // 非法业务类型与后缀/MIME 冲突校验
            assertThatThrownBy(() -> uploadService.generatePresignedUrl(UploadPresignReqDTO.builder()
                    .businessType("unknown_biz").fileName("a.jpg").contentType("image/jpeg").fileSize(100L).build()))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> uploadService.generatePresignedUrl(UploadPresignReqDTO.builder()
                    .businessType("community_media").fileName("a.jpg").contentType("image/png").fileSize(100L).build()))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> uploadService.generatePresignedUrl(UploadPresignReqDTO.builder()
                    .businessType("community_media").fileName("a.exe").contentType("application/octet-stream").fileSize(100L).build()))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void dynamicConfigHotReloadViaEnvironmentChangeEventSupportsRelaxedBindingAndProtectsOldSnapshot() {
        MockEnvironment env = new MockEnvironment();
        GatewayDynamicConfigService svc = GatewayDynamicConfigService.fromEnvironment(env);
        assertThat(svc.current()).isSameAs(svc.get());
        assertThat(svc.isAdmissionEnabled()).isFalse();
        assertThat(svc.getScoringWeights().pinBonus()).isEqualTo(200);
        long initialVersion = svc.getVersion();

        env.setProperty("echofeed.dcc.gateway.community.default_scene", "discover");
        env.setProperty("echofeed.dcc.gateway.community.feed_recall_limit", "150");
        env.setProperty("echofeed.dcc.gateway.community.ranking.pin-bonus", "320");
        env.setProperty("echofeed.dcc.gateway.admission.enabled", "true");
        env.setProperty("echofeed.dcc.gateway.admission.channels.featured.whitelistEnabled", "true");
        env.setProperty("echofeed.dcc.gateway.admission.channels.featured.space_whitelist_ids", "101,202");
        env.setProperty("echofeed.dcc.gateway.admission.channels.featured.comments_enabled", "false");

        svc.onEnvironmentChange(new EnvironmentChangeEvent(Set.of(
                "echofeed.dcc.gateway.community.feed_recall_limit",
                "echofeed.dcc.gateway.admission.enabled"
        )));
        assertThat(svc.getVersion()).isEqualTo(initialVersion + 1);
        assertThat(svc.isAdmissionEnabled()).isTrue();
        assertThat(svc.getFeedRecallLimit()).isEqualTo(150);
        assertThat(svc.getScoringWeights().pinBonus()).isEqualTo(320);
        assertThat(svc.getAdmissionPolicy("featured").isWhitelistEnabled()).isTrue();
        assertThat(svc.getAdmissionPolicy("featured").getSpaceWhitelistIds()).containsExactly(101L, 202L);
        assertThat(svc.getAdmissionPolicy("featured").effectiveCommentsEnabled()).isFalse();

        // 非本前缀的 EnvironmentChangeEvent 应忽略
        long versionAfterValid = svc.getVersion();
        svc.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("logging.level.root", "echofeed.dcc.pool.ranking.base")));
        assertThat(svc.getVersion()).isEqualTo(versionAfterValid);

        // 非法配置预校验拦截并保留上一份有效快照
        env.setProperty("echofeed.dcc.gateway.community.feed_recall_limit", "5000");
        env.setProperty("echofeed.dcc.gateway.community.ranking.read_penalty", "100");
        assertThat(svc.refreshFromEnvironment()).isFalse();
        assertThat(svc.getVersion()).isEqualTo(versionAfterValid);
        assertThat(svc.getFeedRecallLimit()).isEqualTo(150);
    }

    @Test
    void nacosDccGatewayTemplatesShouldBindAndValidateCleanly() throws Exception {
        for (String envDir : List.of("local-java", "prod-java")) {
            Path yamlPath = resolveRepoFile("deploy/nacos/" + envDir + "/DYNAMIC_GROUP/dcc-community-gateway.yaml");
            assertThat(Files.isRegularFile(yamlPath)).isTrue();

            StandardEnvironment env = new StandardEnvironment();
            List<PropertySource<?>> docs = new YamlPropertySourceLoader().load(
                    yamlPath.getFileName().toString(),
                    new FileSystemResource(yamlPath)
            );
            assertThat(docs).hasSize(1);
            env.getPropertySources().addFirst(docs.get(0));

            GatewayDynamicConfigService svc = GatewayDynamicConfigService.fromEnvironment(env);
            assertThat(svc.getVersion()).isEqualTo(1L);
            assertThat(svc.getDefaultScene()).isEqualTo("discover");
            assertThat(svc.getValidScenes()).containsExactly("discover", "featured");
            assertThat(svc.getFeedRecallLimit()).isEqualTo(200);
            assertThat(svc.getScoringWeights().pinBonus()).isEqualTo(200);
            assertThat(svc.getFeedPageSizeDefault("featured")).isEqualTo(10);
            assertThat(svc.getUpload().getAllowedContentTypes()).contains("image/jpeg", "video/mp4");
        }
    }

    @Test
    void likeRateLimitManagerUsesRedisRateLimiterAndFallsBackToCaffeineWindow() {
        // 1. 优先走 base-redis-starter RedisRateLimiter（evalSha）
        RedisRateLimiter redisLimiter = Mockito.mock(RedisRateLimiter.class);
        when(redisLimiter.tryAcquireFixedWindow(eq("community:gateway:like:limit:10"), eq(2L), eq(Duration.ofMinutes(1))))
                .thenReturn(new RateLimitResult(true, 1, 1, 0))
                .thenReturn(new RateLimitResult(false, 3, 0, 50000));

        GatewayProperties props = new GatewayProperties();
        Instant[] nowRef = {Instant.parse("2026-04-15T10:00:00Z")};
        LikeRateLimitManager redisBacked = new LikeRateLimitManager(redisLimiter, props, mutableClock(nowRef));
        assertThat(redisBacked.allow(10L, 2)).isTrue();
        assertThat(redisBacked.allow(10L, 2)).isFalse();

        // 2. Redis 不可用时自动降级有界 Caffeine 窗口计数，过期后恢复配额
        RedisRateLimiter failingLimiter = Mockito.mock(RedisRateLimiter.class);
        when(failingLimiter.tryAcquireFixedWindow(anyString(), anyLong(), any()))
                .thenThrow(new RuntimeException("redis down"));
        LikeRateLimitManager fallback = new LikeRateLimitManager(failingLimiter, props, mutableClock(nowRef));
        assertThat(fallback.allow(10L, 2)).isTrue();
        assertThat(fallback.allow(10L, 2)).isTrue();
        assertThat(fallback.allow(10L, 2)).isFalse();

        nowRef[0] = nowRef[0].plusSeconds(61);
        assertThat(fallback.allow(10L, 2)).isTrue();
    }

    private static Clock mutableClock(Instant[] nowRef) {
        return new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneId.of("UTC");
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return nowRef[0];
            }
        };
    }

    private static Path resolveRepoFile(String relativePathFromRepoRoot) {
        Path cwd = Path.of("").toAbsolutePath().normalize();
        Path direct = cwd.resolve(relativePathFromRepoRoot);
        if (Files.exists(direct)) {
            return direct;
        }
        return cwd.resolve("../..").normalize().resolve(relativePathFromRepoRoot);
    }
}
