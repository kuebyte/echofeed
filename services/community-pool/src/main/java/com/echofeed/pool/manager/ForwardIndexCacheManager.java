package com.echofeed.pool.manager;

import io.github.kuebyte.base.redis.LuaScriptExecutor;
import com.echofeed.pool.constant.PoolRedisKeys;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.BatchOptions;
import org.redisson.api.RBatch;
import org.redisson.api.RFuture;
import org.redisson.api.RMap;
import org.redisson.api.RMapAsync;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 帖子正排 Hash 缓存管理器（基于纯 Redisson + {@link StringCodec#INSTANCE} + 外置 Lua {@code evalSha} Pipeline）。
 * <p>
 * 负责批量读取正排快照、外置 Lua 版本守卫修补、基线存在性探测、埋点计数批写与原子下限钳制点赞更新。
 */
@Slf4j
@Component
public class ForwardIndexCacheManager {

    /**
     * 外置正排快照版本守卫修补 Lua 脚本路径
     */
    public static final String LUA_FORWARD_REPAIR = "lua/pool_forward_repair.lua";

    /**
     * 外置整数 HINCRBY（支持可选下限 0 原子钳制）Lua 脚本路径
     */
    public static final String LUA_HASH_INCR = "lua/pool_hash_incr.lua";

    private static final String CLAMP_DISABLED = "0";
    private static final String CLAMP_NON_NEGATIVE = "1";

    private final RedissonClient redissonClient;
    private final LuaScriptExecutor luaScriptExecutor;

    @Autowired
    public ForwardIndexCacheManager(
            ObjectProvider<RedissonClient> redissonClientProvider,
            ObjectProvider<LuaScriptExecutor> luaScriptExecutorProvider
    ) {
        RedissonClient client = redissonClientProvider != null ? redissonClientProvider.getIfAvailable() : null;
        LuaScriptExecutor executor = luaScriptExecutorProvider != null ? luaScriptExecutorProvider.getIfAvailable() : null;
        this.redissonClient = client;
        this.luaScriptExecutor = (executor != null) ? executor : (client != null ? new LuaScriptExecutor(client) : null);
    }

    public ForwardIndexCacheManager(RedissonClient redissonClient, LuaScriptExecutor luaScriptExecutor) {
        this.redissonClient = redissonClient;
        this.luaScriptExecutor = (luaScriptExecutor != null)
                ? luaScriptExecutor
                : (redissonClient != null ? new LuaScriptExecutor(redissonClient) : null);
    }

    /**
     * 判断正排缓存管理器底层 Redisson 与 Lua 执行器是否均可用。
     */
    public boolean isAvailable() {
        return redissonClient != null && luaScriptExecutor != null;
    }

    /**
     * 使用 {@link RBatch} Pipeline 批量读取多个帖子正排 Hash 的指定字段子集，返回结果与 {@code keys} 位置严格一一对应。
     */
    public List<Map<String, String>> batchGetHashFields(List<String> keys, Set<String> fields) {
        if (keys == null || keys.isEmpty()) {
            return Collections.emptyList();
        }
        RedissonClient client = requireClient();
        RBatch batch = client.createBatch(BatchOptions.defaults());
        List<RFuture<Map<String, String>>> futures = new ArrayList<>(keys.size());
        for (String key : keys) {
            RMapAsync<String, String> map = batch.getMap(key, StringCodec.INSTANCE);
            futures.add(map.getAllAsync(fields));
        }
        batch.execute();

        List<Map<String, String>> out = new ArrayList<>(keys.size());
        for (int i = 0; i < futures.size(); i++) {
            RFuture<Map<String, String>> future = futures.get(i);
            if (!future.isSuccess()) {
                Throwable cause = future.cause();
                log.warn("[pool-redis] 批量读取正排 Hash 单项失败: key={}, err={}",
                        keys.get(i), cause != null ? cause.getMessage() : "unknown");
                out.add(Collections.emptyMap());
                continue;
            }
            Map<String, String> val = future.getNow();
            out.add(val != null ? val : Collections.emptyMap());
        }
        return out;
    }

    /**
     * Pipeline 批量执行主发现流正排缓存原子修补外置 Lua 脚本（{@code evalShaInBatch} + {@code NOSCRIPT} 自动重载一次）。
     */
    public void batchRepairDiscoverSnapshots(Map<Long, List<String>> postIdToArgs) {
        if (!isAvailable() || postIdToArgs == null || postIdToArgs.isEmpty()) {
            return;
        }
        if (!executeRepairBatch(postIdToArgs, true)) {
            log.warn("[pool-redis] 正排修补 Pipeline 遇 NOSCRIPT，重载脚本后重试一次: count={}", postIdToArgs.size());
            luaScriptExecutor.reloadScript(LUA_FORWARD_REPAIR);
            executeRepairBatch(postIdToArgs, false);
        }
    }

    private boolean executeRepairBatch(Map<Long, List<String>> postIdToArgs, boolean allowRetryOnNoScript) {
        RBatch batch = redissonClient.createBatch(BatchOptions.defaults());
        Map<Long, RFuture<Long>> futures = new LinkedHashMap<>(postIdToArgs.size());
        for (Map.Entry<Long, List<String>> entry : postIdToArgs.entrySet()) {
            Object[] argv = entry.getValue().toArray(new Object[0]);
            RFuture<Long> future = luaScriptExecutor.evalShaInBatch(
                    batch,
                    LUA_FORWARD_REPAIR,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.INTEGER,
                    List.of(PoolRedisKeys.postHashKey(entry.getKey())),
                    argv
            );
            futures.put(entry.getKey(), future);
        }
        try {
            batch.execute();
        } catch (RuntimeException ex) {
            if (allowRetryOnNoScript && LuaScriptExecutor.isNoScriptException(ex)) {
                return false;
            }
            log.warn("[pool-redis] 批量修补主发现流正排缓存失败: count={}, err={}",
                    postIdToArgs.size(), ex.getMessage());
            return true;
        }

        boolean hasNoScript = false;
        for (Map.Entry<Long, RFuture<Long>> entry : futures.entrySet()) {
            RFuture<Long> future = entry.getValue();
            if (!future.isSuccess() && future.cause() != null) {
                if (allowRetryOnNoScript && LuaScriptExecutor.isNoScriptException(future.cause())) {
                    hasNoScript = true;
                } else {
                    log.warn("[pool-redis] 单帖正排缓存修补失败: postId={}, err={}",
                            entry.getKey(), future.cause().getMessage());
                }
            }
        }
        return !hasNoScript;
    }

    /**
     * 更新正排 Hash 单个字段。
     */
    public void hSet(String key, String field, String value) {
        RedissonClient client = requireClient();
        RMap<String, String> map = client.getMap(key, StringCodec.INSTANCE);
        map.fastPut(field, value);
    }

    /**
     * 批量更新正排 Hash 多个字段。
     */
    public void hSetFields(String key, Map<String, String> fields) {
        if (fields == null || fields.isEmpty()) {
            return;
        }
        RedissonClient client = requireClient();
        RMap<String, String> map = client.getMap(key, StringCodec.INSTANCE);
        map.putAll(fields);
    }

    /**
     * 批量探测正排 Hash 是否存在指定守卫字段（通常为 {@code status}），返回存活的帖子 ID 集合，防止孤立计数重建残缺键。
     */
    public Set<Long> batchExistingPostIds(Collection<Long> postIds, String field) {
        if (postIds == null || postIds.isEmpty()) {
            return Collections.emptySet();
        }
        RedissonClient client = requireClient();
        RBatch batch = client.createBatch(BatchOptions.defaults());
        Map<Long, RFuture<Boolean>> futures = new LinkedHashMap<>(postIds.size());
        for (Long postId : postIds) {
            if (postId == null) {
                continue;
            }
            futures.put(postId, batch.<String, String>getMap(PoolRedisKeys.postHashKey(postId), StringCodec.INSTANCE)
                    .containsKeyAsync(field));
        }
        if (futures.isEmpty()) {
            return Collections.emptySet();
        }
        batch.execute();

        Set<Long> aliveIds = new LinkedHashSet<>(futures.size());
        for (Map.Entry<Long, RFuture<Boolean>> entry : futures.entrySet()) {
            RFuture<Boolean> future = entry.getValue();
            if (future.isSuccess() && Boolean.TRUE.equals(future.getNow())) {
                aliveIds.add(entry.getKey());
            } else if (!future.isSuccess() && future.cause() != null) {
                log.warn("[pool-redis] 探测正排 Hash 基线失败: postId={}, err={}",
                        entry.getKey(), future.cause().getMessage());
            }
        }
        return aliveIds;
    }

    /**
     * 单次 Pipeline 批量执行外置 Lua 整数 {@code HINCRBY} 与 {@code HSET}（用于埋点消费守卫式回写正排计数、频道 PV、曝光与已读标记）。
     */
    public void flushReportStats(List<HashIncrEntry> increments, List<HashFieldEntry> sets) {
        boolean hasIncr = increments != null && !increments.isEmpty();
        boolean hasSet = sets != null && !sets.isEmpty();
        if (!hasIncr && !hasSet) {
            return;
        }
        RedissonClient client = requireClient();
        LuaScriptExecutor executor = requireLuaExecutor();
        if (!executeFlushReportStats(client, executor, increments, sets, true)) {
            log.warn("[pool-redis] 埋点计数 Pipeline 遇 NOSCRIPT，重载脚本后重试一次");
            executor.reloadScript(LUA_HASH_INCR);
            executeFlushReportStats(client, executor, increments, sets, false);
        }
    }

    private boolean executeFlushReportStats(
            RedissonClient client,
            LuaScriptExecutor executor,
            List<HashIncrEntry> increments,
            List<HashFieldEntry> sets,
            boolean allowRetryOnNoScript
    ) {
        RBatch batch = client.createBatch(BatchOptions.defaults());
        List<RFuture<Long>> scriptFutures = new ArrayList<>();
        if (increments != null) {
            for (HashIncrEntry inc : increments) {
                scriptFutures.add(executor.evalShaInBatch(
                        batch,
                        LUA_HASH_INCR,
                        RScript.Mode.READ_WRITE,
                        RScript.ReturnType.INTEGER,
                        List.of(inc.key()),
                        inc.field(),
                        String.valueOf(inc.delta()),
                        CLAMP_DISABLED
                ));
            }
        }
        if (sets != null) {
            for (HashFieldEntry set : sets) {
                batch.<String, String>getMap(set.key(), StringCodec.INSTANCE)
                        .fastPutAsync(set.field(), set.value());
            }
        }
        try {
            batch.execute();
        } catch (RuntimeException ex) {
            if (allowRetryOnNoScript && LuaScriptExecutor.isNoScriptException(ex)) {
                return false;
            }
            throw ex;
        }
        for (RFuture<Long> future : scriptFutures) {
            if (!future.isSuccess() && future.cause() != null) {
                if (allowRetryOnNoScript && LuaScriptExecutor.isNoScriptException(future.cause())) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 单次 Pipeline 通过外置 Lua 原子更新埋点点赞数并下限钳制为 0（彻底消除先减后判再 HSET 的竞态与额外 N 次 RTT）。
     */
    public void flushTrackLikes(Map<Long, Integer> likes) {
        if (likes == null || likes.isEmpty()) {
            return;
        }
        RedissonClient client = requireClient();
        LuaScriptExecutor executor = requireLuaExecutor();
        if (!executeFlushTrackLikes(client, executor, likes, true)) {
            log.warn("[pool-redis] 埋点点赞 Pipeline 遇 NOSCRIPT，重载脚本后重试一次");
            executor.reloadScript(LUA_HASH_INCR);
            executeFlushTrackLikes(client, executor, likes, false);
        }
    }

    private boolean executeFlushTrackLikes(
            RedissonClient client,
            LuaScriptExecutor executor,
            Map<Long, Integer> likes,
            boolean allowRetryOnNoScript
    ) {
        RBatch batch = client.createBatch(BatchOptions.defaults());
        Map<Long, RFuture<Long>> futures = new LinkedHashMap<>(likes.size());
        for (Map.Entry<Long, Integer> entry : likes.entrySet()) {
            RFuture<Long> future = executor.evalShaInBatch(
                    batch,
                    LUA_HASH_INCR,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.INTEGER,
                    List.of(PoolRedisKeys.postHashKey(entry.getKey())),
                    PoolRedisKeys.FIELD_REAL_LIKE_COUNT,
                    String.valueOf(entry.getValue()),
                    CLAMP_NON_NEGATIVE
            );
            futures.put(entry.getKey(), future);
        }
        try {
            batch.execute();
        } catch (RuntimeException ex) {
            if (allowRetryOnNoScript && LuaScriptExecutor.isNoScriptException(ex)) {
                return false;
            }
            throw ex;
        }
        for (Map.Entry<Long, RFuture<Long>> entry : futures.entrySet()) {
            RFuture<Long> future = entry.getValue();
            if (!future.isSuccess() && future.cause() != null) {
                if (allowRetryOnNoScript && LuaScriptExecutor.isNoScriptException(future.cause())) {
                    return false;
                }
                log.warn("[pool-redis] 原子更新埋点点赞数失败: postId={}, err={}",
                        entry.getKey(), future.cause().getMessage());
            }
        }
        return true;
    }

    private RedissonClient requireClient() {
        if (redissonClient == null) {
            throw new IllegalStateException("RedissonClient 不可用");
        }
        return redissonClient;
    }

    private LuaScriptExecutor requireLuaExecutor() {
        if (luaScriptExecutor == null) {
            throw new IllegalStateException("LuaScriptExecutor 不可用");
        }
        return luaScriptExecutor;
    }

    /**
     * Hash 键值条目。
     */
    public record HashFieldEntry(String key, String field, String value) {
    }

    /**
     * Hash 整数自增条目。
     */
    public record HashIncrEntry(String key, String field, long delta) {
    }
}
