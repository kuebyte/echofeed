package com.echofeed.post.manager;

import io.github.kuebyte.base.redis.LuaScriptExecutor;
import io.github.kuebyte.base.redis.RateLimitResult;
import io.github.kuebyte.base.redis.RedisRateLimiter;
import com.echofeed.post.config.DynamicPostConfigService;
import com.echofeed.post.constant.PostRedisKeys;
import com.echofeed.post.vo.post.PostDetailVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RScript;
import org.redisson.api.RSet;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 帖子详情与用户点赞集合 Redis 缓存管理器（纯 Redisson {@link StringCodec#INSTANCE} + 外置 Lua {@code evalSha}，零 Lettuce）。
 * <ul>
 *     <li>帖子详情键：{@code community:post:detail:{id}}（TTL 5min + 0~30s 随机抖动防雪崩）；</li>
 *     <li>用户点赞集合键：{@code community:user:like:{uid}}（含哨兵 {@code "0"} 与 24h 滑动 TTL，
 *     批量查态采用外置 Lua {@code SMISMEMBER} 避免 {@code SMEMBERS} 大 Key 全量拉取）。</li>
 * </ul>
 */
@Slf4j
@Component
public class PostCacheManager {

    private static final String LUA_CONDITIONAL_ADD = "lua/user_like_conditional_add.lua";
    private static final String LUA_CONDITIONAL_REM = "lua/user_like_conditional_rem.lua";
    private static final String LUA_WARM_ATOMIC = "lua/user_like_warm_atomic.lua";
    private static final String LUA_BATCH_CHECK = "lua/user_like_batch_check.lua";

    private static final Duration BASE_DETAIL_TTL = Duration.ofMinutes(5);
    private static final Duration USER_LIKE_TTL = Duration.ofHours(24);

    private final RedissonClient redissonClient;
    private final LuaScriptExecutor luaScriptExecutor;
    private final RedisRateLimiter redisRateLimiter;
    private final DynamicPostConfigService dynamicConfigService;
    private final ObjectMapper objectMapper;

    @Autowired
    public PostCacheManager(
            ObjectProvider<RedissonClient> redissonProvider,
            ObjectProvider<LuaScriptExecutor> luaScriptExecutorProvider,
            ObjectProvider<RedisRateLimiter> rateLimiterProvider,
            DynamicPostConfigService dynamicConfigService,
            ObjectMapper objectMapper
    ) {
        this(
                redissonProvider != null ? redissonProvider.getIfAvailable() : null,
                luaScriptExecutorProvider != null ? luaScriptExecutorProvider.getIfAvailable() : null,
                rateLimiterProvider != null ? rateLimiterProvider.getIfAvailable() : null,
                dynamicConfigService,
                objectMapper
        );
    }

    /**
     * 供单元测试直接构造。
     */
    public PostCacheManager(
            RedissonClient redissonClient,
            LuaScriptExecutor luaScriptExecutor,
            RedisRateLimiter redisRateLimiter,
            DynamicPostConfigService dynamicConfigService,
            ObjectMapper objectMapper
    ) {
        this.redissonClient = redissonClient;
        this.luaScriptExecutor = luaScriptExecutor != null
                ? luaScriptExecutor
                : (redissonClient != null ? new LuaScriptExecutor(redissonClient) : null);
        this.redisRateLimiter = redisRateLimiter;
        this.dynamicConfigService = dynamicConfigService;
        this.objectMapper = objectMapper;
    }

    /**
     * 读取帖子公开详情 Redis 缓存（未命中或异常返回 {@code null}）。
     */
    public PostDetailVO getPostDetail(long postId) {
        if (redissonClient == null || postId <= 0L) {
            return null;
        }
        try {
            RBucket<String> bucket = redissonClient.getBucket(PostRedisKeys.detailKey(postId), StringCodec.INSTANCE);
            String json = bucket.get();
            if (json == null || json.isBlank()) {
                return null;
            }
            return objectMapper.readValue(json, PostDetailVO.class);
        } catch (Exception ex) {
            log.warn("读取帖子详情缓存失败 postId={}: {}", postId, ex.getMessage());
            return null;
        }
    }

    /**
     * 写入帖子公开详情 Redis 缓存（5 分钟基础 TTL + 0~30 秒随机抖动）。
     */
    public void putPostDetail(long postId, PostDetailVO detail) {
        if (redissonClient == null || postId <= 0L || detail == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(detail);
            long jitterSec = ThreadLocalRandom.current().nextLong(0L, 31L);
            Duration ttl = BASE_DETAIL_TTL.plusSeconds(jitterSec);
            redissonClient.getBucket(PostRedisKeys.detailKey(postId), StringCodec.INSTANCE).set(json, ttl);
        } catch (Exception ex) {
            log.warn("写入帖子详情缓存失败 postId={}: {}", postId, ex.getMessage());
        }
    }

    /**
     * 主动失效帖子详情 Redis 缓存。
     */
    public void evictPostDetail(long postId) {
        if (redissonClient == null || postId <= 0L) {
            return;
        }
        try {
            redissonClient.getBucket(PostRedisKeys.detailKey(postId), StringCodec.INSTANCE).delete();
        } catch (Exception ex) {
            log.warn("删除帖子详情缓存失败 postId={}: {}", postId, ex.getMessage());
        }
    }

    /**
     * 检查用户点赞频率限制（动态阈值来自 {@code dcc-community-post.yaml}，异常时降级放行）。
     */
    public boolean allowLikeAction(long userId) {
        if (redisRateLimiter == null || userId <= 0L) {
            return true;
        }
        try {
            int limit = dynamicConfigService.getLikePostRateLimitPerMinute();
            RateLimitResult res = redisRateLimiter.tryAcquireFixedWindow(
                    PostRedisKeys.likeRateLimitKey(userId), limit, Duration.ofMinutes(1));
            return res == null || res.allowed();
        } catch (Exception ex) {
            log.warn("点赞限流异常，已降级放行 userId={}: {}", userId, ex.getMessage());
            return true;
        }
    }

    /**
     * 尝试从用户点赞缓存集合判断单个帖子是否已点赞；集合未预热时返回 {@code null}。
     */
    public Boolean isLikedIfCached(long userId, long postId) {
        if (userId <= 0L || postId <= 0L) {
            return null;
        }
        Set<Long> liked = batchGetLikedPostIdsIfCached(userId, List.of(postId));
        if (liked == null) {
            return null;
        }
        return liked.contains(postId);
    }

    /**
     * 通过外置 Lua（{@code EXISTS + EXPIRE + SMISMEMBER}）批量判断用户对目标帖子的点赞态，
     * 避免 {@code SMEMBERS} 全量拉取大集合；若集合尚未预热或缓存不可用则返回 {@code null}。
     */
    public Set<Long> batchGetLikedPostIdsIfCached(long userId, Collection<Long> postIds) {
        if (luaScriptExecutor == null || userId <= 0L || postIds == null || postIds.isEmpty()) {
            return null;
        }
        List<Long> validIds = new ArrayList<>(postIds.size());
        for (Long pid : postIds) {
            if (pid != null && pid > 0L) {
                validIds.add(pid);
            }
        }
        if (validIds.isEmpty()) {
            return Collections.emptySet();
        }
        try {
            Object[] args = new Object[validIds.size() + 1];
            args[0] = Long.toString(USER_LIKE_TTL.toSeconds());
            for (int i = 0; i < validIds.size(); i++) {
                args[i + 1] = Long.toString(validIds.get(i));
            }
            List<Object> raw = luaScriptExecutor.evalSha(
                    LUA_BATCH_CHECK,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.MULTI,
                    Collections.singletonList(PostRedisKeys.userLikeKey(userId)),
                    args
            );
            if (raw == null || raw.isEmpty()) {
                return null;
            }
            long existsFlag = toLong(raw.getFirst());
            if (existsFlag <= 0L) {
                return null;
            }
            Set<Long> liked = new LinkedHashSet<>();
            int limit = Math.min(validIds.size(), raw.size() - 1);
            for (int i = 0; i < limit; i++) {
                if (toLong(raw.get(i + 1)) == 1L) {
                    liked.add(validIds.get(i));
                }
            }
            return liked;
        } catch (Exception ex) {
            log.warn("批量读取用户点赞集合失败（SMISMEMBER Lua） userId={}: {}", userId, ex.getMessage());
            return null;
        }
    }

    /**
     * 回源 PG 后通过外置 Lua 原子预热用户点赞集合（写入哨兵 {@code "0"} + 分块 {@code SADD} + 24h {@code EXPIRE}）。
     */
    public void warmUserLikeSet(long userId, Collection<Long> likedPostIds) {
        if (userId <= 0L) {
            return;
        }
        String key = PostRedisKeys.userLikeKey(userId);
        List<String> strIds = new ArrayList<>();
        if (likedPostIds != null) {
            for (Long id : likedPostIds) {
                if (id != null && id > 0L) {
                    strIds.add(Long.toString(id));
                }
            }
        }
        if (luaScriptExecutor != null) {
            try {
                Object[] args = new Object[strIds.size() + 2];
                args[0] = Long.toString(USER_LIKE_TTL.toSeconds());
                args[1] = PostRedisKeys.USER_LIKE_SENTINEL;
                for (int i = 0; i < strIds.size(); i++) {
                    args[i + 2] = strIds.get(i);
                }
                luaScriptExecutor.evalSha(
                        LUA_WARM_ATOMIC,
                        RScript.Mode.READ_WRITE,
                        RScript.ReturnType.INTEGER,
                        Collections.singletonList(key),
                        args
                );
                return;
            } catch (Exception ex) {
                log.warn("原子预热用户点赞集合失败 userId={}: {}", userId, ex.getMessage());
                return;
            }
        }
        if (redissonClient != null) {
            try {
                RSet<String> set = redissonClient.getSet(key, StringCodec.INSTANCE);
                set.add(PostRedisKeys.USER_LIKE_SENTINEL);
                if (!strIds.isEmpty()) {
                    set.addAll(strIds);
                }
                set.expire(USER_LIKE_TTL);
            } catch (Exception ex) {
                log.warn("降级预热用户点赞集合失败 userId={}: {}", userId, ex.getMessage());
            }
        }
    }

    /**
     * 点赞成功后通过外置 Lua 原子同步已存在的用户点赞缓存集合。
     */
    public void onLikeAdded(long userId, long postId) {
        evalUserLikeMutation(LUA_CONDITIONAL_ADD, userId, postId);
    }

    /**
     * 取消点赞成功后通过外置 Lua 原子同步已存在的用户点赞缓存集合。
     */
    public void onLikeRemoved(long userId, long postId) {
        evalUserLikeMutation(LUA_CONDITIONAL_REM, userId, postId);
    }

    private void evalUserLikeMutation(String scriptPath, long userId, long postId) {
        if (luaScriptExecutor == null || userId <= 0L || postId <= 0L) {
            return;
        }
        try {
            luaScriptExecutor.evalSha(
                    scriptPath,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.INTEGER,
                    Collections.singletonList(PostRedisKeys.userLikeKey(userId)),
                    Long.toString(postId),
                    Long.toString(USER_LIKE_TTL.toSeconds())
            );
        } catch (Exception ex) {
            log.warn("同步用户点赞缓存失败 script={}, userId={}, postId={}: {}",
                    scriptPath, userId, postId, ex.getMessage());
        }
    }

    private static long toLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        if (val == null) {
            return 0L;
        }
        try {
            return Long.parseLong(val.toString().trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }
}
