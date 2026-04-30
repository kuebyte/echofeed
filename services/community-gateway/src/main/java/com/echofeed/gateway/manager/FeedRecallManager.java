package com.echofeed.gateway.manager;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.gateway.config.DynamicGatewayConfig;
import com.echofeed.gateway.config.GatewayConfiguration;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.config.GatewayProperties;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.model.ActiveScenePin;
import com.echofeed.gateway.model.PostProjection;
import com.echofeed.gateway.model.RecalledPost;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Feed 召回与批量数据读取管理器：
 * <ul>
 *     <li>通过原生 Caffeine {@link Cache#get} 自动合并同键并发回源并统一管理写后过期淘汰；</li>
 *     <li>封装多场景活跃置顶加载、多路倒排召回（含 {@code community-post /api/v1/posts/all} 故障降级与 RRF 融合）；</li>
 *     <li>封装正排批量读取（含分片 {@code batch-detail} 降级）以及用户点击/曝光状态容错查询。</li>
 * </ul>
 */
@Slf4j
@Component
public class FeedRecallManager {

    private static final int MAX_DETAIL_BATCH_SIZE = 50;
    private static final Duration ACTIVE_PIN_CACHE_TTL = Duration.ofSeconds(5);
    private static final Duration RECALL_CACHE_TTL = Duration.ofSeconds(5);

    private final PoolDownstreamManager poolManager;
    private final PostDownstreamManager postManager;
    private final FeedRankingManager rankingManager;
    private final GatewayDynamicConfigService dynamicConfig;
    private final GatewayProperties gatewayProperties;
    private final AsyncTaskExecutor virtualExecutor;
    private final Clock clock;

    private final Cache<String, List<Long>> recallCache;
    private final Cache<String, List<ActiveScenePin>> activePinCache;

    @Autowired
    public FeedRecallManager(
            PoolDownstreamManager poolManager,
            PostDownstreamManager postManager,
            FeedRankingManager rankingManager,
            GatewayDynamicConfigService dynamicConfig,
            GatewayProperties gatewayProperties,
            @Qualifier(GatewayConfiguration.GATEWAY_VIRTUAL_EXECUTOR_BEAN) AsyncTaskExecutor virtualExecutor,
            ObjectProvider<Clock> clockProvider
    ) {
        this(
                poolManager,
                postManager,
                rankingManager,
                dynamicConfig,
                gatewayProperties,
                virtualExecutor,
                clockProvider != null ? clockProvider.getIfAvailable(() -> Clock.system(CommunityConstants.DEFAULT_ZONE))
                        : Clock.system(CommunityConstants.DEFAULT_ZONE)
        );
    }

    public FeedRecallManager(
            PoolDownstreamManager poolManager,
            PostDownstreamManager postManager,
            FeedRankingManager rankingManager,
            GatewayDynamicConfigService dynamicConfig,
            GatewayProperties gatewayProperties,
            AsyncTaskExecutor virtualExecutor,
            Clock clock
    ) {
        this.poolManager = poolManager;
        this.postManager = postManager;
        this.rankingManager = rankingManager;
        this.dynamicConfig = dynamicConfig;
        this.gatewayProperties = gatewayProperties != null ? gatewayProperties : new GatewayProperties();
        this.virtualExecutor = virtualExecutor;
        this.clock = clock != null ? clock : Clock.system(CommunityConstants.DEFAULT_ZONE);

        long maxSize = Math.max(this.gatewayProperties.getLocalCache().getMaximumSize(), 1000L);
        this.recallCache = Caffeine.newBuilder()
                .maximumSize(maxSize)
                .expireAfterWrite(RECALL_CACHE_TTL)
                .ticker(() -> TimeUnit.MILLISECONDS.toNanos(this.clock.millis()))
                .build();
        this.activePinCache = Caffeine.newBuilder()
                .maximumSize(64L)
                .expireAfterWrite(ACTIVE_PIN_CACHE_TTL)
                .ticker(() -> TimeUnit.MILLISECONDS.toNanos(this.clock.millis()))
                .build();
    }

    /**
     * 加载指定业务场景的活跃置顶列表（5 秒 Caffeine 本地缓存 + 自动并发合并，失败时静默降级）。
     */
    public PinLoadOutcome loadScenePins(String scene) {
        if (postManager == null || !postManager.isPinClientAvailable()) {
            return new PinLoadOutcome(false, List.of());
        }
        try {
            List<ActiveScenePin> pins = activePinCache.get(scene, key -> {
                List<ActiveScenePin> loaded = postManager.getActiveScenePins(key);
                return loaded != null ? List.copyOf(loaded) : List.of();
            });
            return new PinLoadOutcome(true, pins != null ? pins : List.of());
        } catch (Exception ex) {
            log.warn("加载多场景置顶失败（降级旧置顶）scene={} err={}", scene, ex.getMessage());
            return new PinLoadOutcome(false, List.of());
        }
    }

    /**
     * 执行单路或多路倒排召回（多路走 Spring 托管虚拟线程并发召回并执行 RRF 融合）。
     */
    public List<Long> runRecall(String scene, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        GatewayProperties.FeedStrategyRule rule = gatewayProperties.getFeedStrategy().get(scene);
        List<String> channels = (rule != null && !rule.getRecallChannels().isEmpty())
                ? rule.getRecallChannels()
                : List.of(scene + "_recall");

        if (channels.size() == 1) {
            try {
                return recallInvertedWithFallback(scene, limit);
            } catch (Exception ex) {
                log.warn("Feed 倒排召回失败（降级空列表）scene={} err={}", scene, ex.getMessage());
                return List.of();
            }
        }

        List<CompletableFuture<List<RecalledPost>>> futures = new ArrayList<>(channels.size());
        for (String ignoredChannel : channels) {
            CompletableFuture<List<RecalledPost>> future = CompletableFuture.supplyAsync(() -> {
                try {
                    List<Long> ids = recallInvertedWithFallback(scene, limit);
                    List<RecalledPost> recalled = new ArrayList<>(ids.size());
                    for (int i = 0; i < ids.size(); i++) {
                        recalled.add(new RecalledPost(ids.get(i), i + 1));
                    }
                    return recalled;
                } catch (Exception ex) {
                    log.warn("多路召回子源失败（单路降级）scene={} err={}", scene, ex.getMessage());
                    return List.of();
                }
            }, virtualExecutor);
            futures.add(future);
        }

        List<List<RecalledPost>> allLists = new ArrayList<>(futures.size());
        for (CompletableFuture<List<RecalledPost>> future : futures) {
            allLists.add(future.join());
        }
        return rankingManager.rrfMerge(allLists, 0);
    }

    /**
     * 批量读取正排投影（优先读取 community-pool 正排，异常时按配置分片降级 community-post batch-detail）。
     */
    public List<PostProjection> batchReadPostsWithFallback(List<Long> postIds, int communityType, Long userId) {
        if (postIds == null || postIds.isEmpty()) {
            return Collections.emptyList();
        }
        if (poolManager != null && poolManager.isAvailable()) {
            try {
                return poolManager.batchGetForwardIndex(postIds, communityType);
            } catch (Exception poolErr) {
                DynamicGatewayConfig.FallbackConfig fb = dynamicConfig.getFallback();
                if (!fb.isEnabled() || postManager == null || !postManager.isPostClientAvailable()) {
                    if (poolErr instanceof BusinessException be) {
                        throw be;
                    }
                    throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                            "pool forward index failed", "upstream_unavailable", poolErr);
                }
                log.warn("正排索引降级至 community-post batch-detail count={} community_type={} err={}",
                        postIds.size(), communityType, poolErr.getMessage());
                return fallbackBatchReadFromPost(postIds, communityType, userId, poolErr);
            }
        }
        if (postManager != null && postManager.isPostClientAvailable() && dynamicConfig.getFallback().isEnabled()) {
            return fallbackBatchReadFromPost(postIds, communityType, userId, null);
        }
        throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                "pool client unavailable", "upstream_unavailable");
    }

    /**
     * 容错读取用户已点击帖子 ID 集合（游客或下游异常时返回空集合）。
     */
    public Set<Long> readUserClickedGracefully(long uid) {
        if (poolManager == null || !poolManager.isAvailable() || uid <= 0L) {
            return Collections.emptySet();
        }
        try {
            Set<Long> clicked = poolManager.getUserClicked(uid);
            return clicked != null ? clicked : Collections.emptySet();
        } catch (Exception ex) {
            log.warn("读取用户已读集合降级 uid={} err={}", uid, ex.getMessage());
            return Collections.emptySet();
        }
    }

    /**
     * 容错读取用户对候选帖子的累计曝光次数（游客或下游异常时返回空映射）。
     */
    public Map<Long, Integer> readUserExposuresGracefully(long uid, List<Long> postIds) {
        if (poolManager == null || !poolManager.isAvailable() || uid <= 0L || postIds == null || postIds.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            Map<Long, Integer> exposures = poolManager.getUserPostExposure(uid, postIds);
            return exposures != null ? exposures : Collections.emptyMap();
        } catch (Exception ex) {
            log.warn("读取用户累计曝光次数降级 uid={} err={}", uid, ex.getMessage());
            return Collections.emptyMap();
        }
    }

    private List<Long> recallInvertedWithFallback(String scene, int limit) {
        String cacheKey = "recall:" + scene + ":" + limit;
        DynamicGatewayConfig.FallbackConfig fb = dynamicConfig.getFallback();
        if (fb.isUseLocalCache()) {
            // Caffeine Cache.get 对空结果返回 null 不入缓存，且自动合并同 key 并发回源
            List<Long> cachedOrLoaded = recallCache.get(cacheKey, key -> {
                List<Long> loaded = fetchInvertedWithFallback(scene, limit, fb);
                return (loaded != null && !loaded.isEmpty()) ? List.copyOf(loaded) : null;
            });
            return cachedOrLoaded != null ? cachedOrLoaded : List.of();
        }
        List<Long> loaded = fetchInvertedWithFallback(scene, limit, fb);
        return loaded != null ? loaded : List.of();
    }

    private List<Long> fetchInvertedWithFallback(
            String scene,
            int limit,
            DynamicGatewayConfig.FallbackConfig fb
    ) {
        if (poolManager != null && poolManager.isAvailable()) {
            try {
                List<Long> recalled = poolManager.recallInverted(scene, limit);
                return recalled != null ? List.copyOf(recalled) : List.of();
            } catch (Exception poolErr) {
                if (fb.isEnabled() && fb.isPostAllFallbackEnabled()
                        && postManager != null && postManager.isPostClientAvailable()) {
                    int fallbackLimit = dynamicConfig.getAllPostsLimit();
                    log.warn("pool 倒排召回失败，降级调用 community-post /api/v1/posts/all scene={} limit={} err={}",
                            scene, fallbackLimit, poolErr.getMessage());
                    try {
                        List<Long> fallbackIds = postManager.getAllPostIds(fallbackLimit);
                        return fallbackIds != null ? List.copyOf(fallbackIds) : List.of();
                    } catch (Exception fbErr) {
                        log.warn("降级调用 community-post /api/v1/posts/all 同样失败 scene={} err={}",
                                scene, fbErr.getMessage());
                        throw wrapUpstreamError("recall failed", poolErr);
                    }
                }
                throw wrapUpstreamError("recall failed", poolErr);
            }
        }
        if (fb.isEnabled() && fb.isPostAllFallbackEnabled()
                && postManager != null && postManager.isPostClientAvailable()) {
            List<Long> fallbackIds = postManager.getAllPostIds(dynamicConfig.getAllPostsLimit());
            return fallbackIds != null ? List.copyOf(fallbackIds) : List.of();
        }
        throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                "pool client unavailable", "upstream_unavailable");
    }

    private List<PostProjection> fallbackBatchReadFromPost(
            List<Long> postIds,
            int communityType,
            Long userId,
            Exception primaryErr
    ) {
        List<PostProjection> out = new ArrayList<>(postIds.size());
        for (int start = 0; start < postIds.size(); start += MAX_DETAIL_BATCH_SIZE) {
            int end = Math.min(start + MAX_DETAIL_BATCH_SIZE, postIds.size());
            try {
                out.addAll(postManager.batchGetPostDetails(postIds.subList(start, end), communityType, userId));
            } catch (Exception fbErr) {
                log.warn("正排降级调用 batch-detail 失败 start={} end={} err={}", start, end, fbErr.getMessage());
                if (out.isEmpty()) {
                    if (primaryErr instanceof BusinessException be) {
                        throw be;
                    }
                    throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                            "fallback post detail failed", "upstream_unavailable", fbErr);
                }
                break;
            }
        }
        return out;
    }

    private static RuntimeException wrapUpstreamError(String message, Exception cause) {
        if (cause instanceof RuntimeException re) {
            return re;
        }
        return new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE, message, "upstream_unavailable", cause);
    }

    /**
     * 多场景活跃置顶加载结果。
     */
    public record PinLoadOutcome(boolean authoritative, List<ActiveScenePin> pins) {
    }
}
