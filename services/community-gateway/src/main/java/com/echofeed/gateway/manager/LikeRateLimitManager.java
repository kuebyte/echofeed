package com.echofeed.gateway.manager;

import io.github.kuebyte.base.redis.RateLimitResult;
import io.github.kuebyte.base.redis.RedisRateLimiter;
import com.echofeed.gateway.config.GatewayProperties;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.constant.GatewayRedisKeyConstants;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 精选频道点赞防刷限流管理器：
 * <ul>
 *     <li>优先复用 {@code base-redis-starter} 的 {@link RedisRateLimiter#tryAcquireFixedWindow}（外置 Lua 脚本 {@code evalSha} 原子限流）；</li>
 *     <li>当 Redis 不可用或调用异常时自动降级为有界 Caffeine 进程内窗口计数器（按集群节点数均摊单 Pod 限额）。</li>
 * </ul>
 */
@Slf4j
@Component
public class LikeRateLimitManager {

    private static final Duration RATE_LIMIT_WINDOW = Duration.ofMinutes(1);
    private static final long LOCAL_CACHE_MAX_SIZE = 20_000L;

    private final RedisRateLimiter redisRateLimiter;
    private final GatewayProperties gatewayProperties;
    private final Clock clock;
    private final Cache<Long, AtomicInteger> localFallbackCounters;

    @Autowired
    public LikeRateLimitManager(
            ObjectProvider<RedisRateLimiter> redisRateLimiterProvider,
            GatewayProperties gatewayProperties,
            ObjectProvider<Clock> clockProvider
    ) {
        this(
                redisRateLimiterProvider != null ? redisRateLimiterProvider.getIfAvailable() : null,
                gatewayProperties,
                clockProvider != null ? clockProvider.getIfAvailable(() -> Clock.system(CommunityConstants.DEFAULT_ZONE))
                        : Clock.system(CommunityConstants.DEFAULT_ZONE)
        );
    }

    public LikeRateLimitManager(
            RedisRateLimiter redisRateLimiter,
            GatewayProperties gatewayProperties,
            Clock clock
    ) {
        this.redisRateLimiter = redisRateLimiter;
        this.gatewayProperties = gatewayProperties != null ? gatewayProperties : new GatewayProperties();
        this.clock = clock != null ? clock : Clock.system(CommunityConstants.DEFAULT_ZONE);
        this.localFallbackCounters = Caffeine.newBuilder()
                .maximumSize(LOCAL_CACHE_MAX_SIZE)
                .expireAfterWrite(RATE_LIMIT_WINDOW)
                .ticker(() -> TimeUnit.MILLISECONDS.toNanos(this.clock.millis()))
                .build();
    }

    /**
     * 校验指定用户在当前 1 分钟固定窗口内是否允许执行点赞操作。
     *
     * @param uid   用户主键 ID
     * @param limit 每分钟允许最大次数（<=0 表示不限流）
     * @return {@code true} 表示放行，{@code false} 表示触发限流
     */
    public boolean allow(long uid, int limit) {
        if (limit <= 0) {
            return true;
        }
        if (redisRateLimiter != null) {
            try {
                String key = GatewayRedisKeyConstants.KEY_PREFIX_LIKE_RATE_LIMIT + uid;
                RateLimitResult result = redisRateLimiter.tryAcquireFixedWindow(key, limit, RATE_LIMIT_WINDOW);
                return result.allowed();
            } catch (Exception ex) {
                log.warn("Redis 点赞限流异常，降级本地 Caffeine 窗口计数 uid={} err={}", uid, ex.getMessage());
            }
        }
        return allowLocally(uid, resolvePerPodLimit(limit));
    }

    private boolean allowLocally(long uid, int perPodLimit) {
        if (perPodLimit <= 0) {
            return false;
        }
        AtomicInteger counter = localFallbackCounters.get(uid, k -> new AtomicInteger(0));
        if (counter == null) {
            return true;
        }
        return counter.incrementAndGet() <= perPodLimit;
    }

    private int resolvePerPodLimit(int clusterLimit) {
        int clusterSize = gatewayProperties.getClusterSize() > 1 ? gatewayProperties.getClusterSize() : 1;
        return Math.max(1, clusterLimit / clusterSize);
    }
}
