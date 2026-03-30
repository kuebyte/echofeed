package com.echofeed.pool.manager;

import io.github.kuebyte.base.redis.LuaScriptExecutor;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.manager.ForwardIndexCacheManager.HashFieldEntry;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.BatchOptions;
import org.redisson.api.RBatch;
import org.redisson.api.RBucket;
import org.redisson.api.RFuture;
import org.redisson.api.RMap;
import org.redisson.api.RMapAsync;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户行为与会话去重缓存管理器（基于纯 Redisson + {@link StringCodec#INSTANCE} + 外置 Lua {@code evalSha} Pipeline）。
 * <p>
 * 负责用户曝光计数、已点击集合、有效浏览/完读永久去重（{@code HSETNX}/{@code HDEL}）、
 * 当日场景浏览时长单脚本原子累加与会话分页去重 Hash 读写。
 */
@Slf4j
@Component
public class UserBehaviorCacheManager {

    /**
     * 外置当日浏览时长 + 最后写入时间戳原子累加 Lua 脚本路径
     */
    public static final String LUA_BROWSE_DURATION = "lua/pool_browse_duration.lua";

    private final RedissonClient redissonClient;
    private final LuaScriptExecutor luaScriptExecutor;

    @Autowired
    public UserBehaviorCacheManager(
            ObjectProvider<RedissonClient> redissonClientProvider,
            ObjectProvider<LuaScriptExecutor> luaScriptExecutorProvider
    ) {
        RedissonClient client = redissonClientProvider != null ? redissonClientProvider.getIfAvailable() : null;
        LuaScriptExecutor executor = luaScriptExecutorProvider != null ? luaScriptExecutorProvider.getIfAvailable() : null;
        this.redissonClient = client;
        this.luaScriptExecutor = (executor != null) ? executor : (client != null ? new LuaScriptExecutor(client) : null);
    }

    public UserBehaviorCacheManager(RedissonClient redissonClient, LuaScriptExecutor luaScriptExecutor) {
        this.redissonClient = redissonClient;
        this.luaScriptExecutor = (luaScriptExecutor != null)
                ? luaScriptExecutor
                : (redissonClient != null ? new LuaScriptExecutor(redissonClient) : null);
    }

    /**
     * 判断用户行为缓存管理器底层 Redisson 与 Lua 执行器是否均可用。
     */
    public boolean isAvailable() {
        return redissonClient != null && luaScriptExecutor != null;
    }

    /**
     * 批量读取指定 Hash 键的字段子集（用于用户曝光次数查询）。
     */
    public Map<String, String> getHashFields(String key, Set<String> fields) {
        if (fields == null || fields.isEmpty()) {
            return Collections.emptyMap();
        }
        RedissonClient client = requireClient();
        RMap<String, String> map = client.getMap(key, StringCodec.INSTANCE);
        Map<String, String> res = map.getAll(fields);
        return res != null ? res : Collections.emptyMap();
    }

    /**
     * 读取指定 Hash 键的全部字段名集合（用于用户已点击帖子集合与会话去重查询）。
     */
    public Set<String> getHashKeys(String key) {
        RedissonClient client = requireClient();
        RMap<String, String> map = client.getMap(key, StringCodec.INSTANCE);
        Set<String> keys = map.readAllKeySet();
        return keys != null ? keys : Collections.emptySet();
    }

    /**
     * 批量执行 {@code HSETNX}（用于 {@code view} / {@code finish_read} 用户维度永久去重），返回与入参同序的首次置位标记列表。
     */
    public List<Boolean> batchHSetNx(List<HashFieldEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return Collections.emptyList();
        }
        RedissonClient client = requireClient();
        RBatch batch = client.createBatch(BatchOptions.defaults());
        List<RFuture<Boolean>> futures = new ArrayList<>(entries.size());
        for (HashFieldEntry entry : entries) {
            futures.add(batch.<String, String>getMap(entry.key(), StringCodec.INSTANCE)
                    .fastPutIfAbsentAsync(entry.field(), entry.value()));
        }
        batch.execute();

        List<Boolean> out = new ArrayList<>(entries.size());
        for (int i = 0; i < futures.size(); i++) {
            RFuture<Boolean> future = futures.get(i);
            if (!future.isSuccess()) {
                Throwable cause = future.cause();
                throw new IllegalStateException("批量 HSETNX 去重失败: key=" + entries.get(i).key(), cause);
            }
            out.add(Boolean.TRUE.equals(future.getNow()));
        }
        return out;
    }

    /**
     * 批量执行 {@code HDEL}（用于 PG 统计写入失败时回滚本批首次置位的去重标记）。
     */
    public void batchHDel(List<HashFieldEntry> entries) {
        if (redissonClient == null || entries == null || entries.isEmpty()) {
            return;
        }
        RBatch batch = redissonClient.createBatch(BatchOptions.defaults());
        for (HashFieldEntry entry : entries) {
            batch.<String, String>getMap(entry.key(), StringCodec.INSTANCE)
                    .fastRemoveAsync(entry.field());
        }
        batch.execute();
    }

    /**
     * 读取纯字符串键值（用于当日场景浏览时长校验）。
     */
    public String getString(String key) {
        RedissonClient client = requireClient();
        RBucket<String> bucket = client.getBucket(key, StringCodec.INSTANCE);
        return bucket.get();
    }

    /**
     * 单脚本原子累加当日场景浏览时长并更新最后写入时间戳键（均在次日 CST 零点过期，单次 {@code evalSha} RTT）。
     */
    public void incrBrowseDurationAndTs(
            String durationKey,
            long seconds,
            long expireAtUnix,
            String tsKey,
            long nowUnix
    ) {
        LuaScriptExecutor executor = requireLuaExecutor();
        executor.evalSha(
                LUA_BROWSE_DURATION,
                RScript.Mode.READ_WRITE,
                RScript.ReturnType.INTEGER,
                List.of(durationKey, tsKey),
                String.valueOf(seconds),
                String.valueOf(expireAtUnix),
                String.valueOf(nowUnix)
        );
    }

    /**
     * 单次 {@link RBatch} Pipeline 批量执行当日场景浏览时长 + 时间戳外置 Lua 脚本，将 2N 次 RTT 压缩为 1 次 Pipeline RTT。
     */
    public void batchIncrBrowseDurationAndTs(List<BrowseDurationWriteEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        RedissonClient client = requireClient();
        LuaScriptExecutor executor = requireLuaExecutor();
        if (!executeBrowseDurationBatch(client, executor, entries, true)) {
            log.warn("[pool-redis] 批量浏览时长 Pipeline 遇 NOSCRIPT，重载脚本后重试一次: count={}", entries.size());
            executor.reloadScript(LUA_BROWSE_DURATION);
            executeBrowseDurationBatch(client, executor, entries, false);
        }
    }

    private boolean executeBrowseDurationBatch(
            RedissonClient client,
            LuaScriptExecutor executor,
            List<BrowseDurationWriteEntry> entries,
            boolean allowRetryOnNoScript
    ) {
        RBatch batch = client.createBatch(BatchOptions.defaults());
        List<RFuture<Long>> futures = new ArrayList<>(entries.size());
        for (BrowseDurationWriteEntry entry : entries) {
            futures.add(executor.evalShaInBatch(
                    batch,
                    LUA_BROWSE_DURATION,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.INTEGER,
                    List.of(entry.durationKey(), entry.tsKey()),
                    String.valueOf(entry.seconds()),
                    String.valueOf(entry.expireAtUnix()),
                    String.valueOf(entry.nowUnix())
            ));
        }
        try {
            batch.execute();
        } catch (RuntimeException ex) {
            if (allowRetryOnNoScript && LuaScriptExecutor.isNoScriptException(ex)) {
                return false;
            }
            throw ex;
        }
        for (int i = 0; i < futures.size(); i++) {
            RFuture<Long> future = futures.get(i);
            if (!future.isSuccess() && future.cause() != null) {
                if (allowRetryOnNoScript && LuaScriptExecutor.isNoScriptException(future.cause())) {
                    return false;
                }
                log.warn("[pool-redis] 批量累加当日浏览时长单项失败: key={}, err={}",
                        entries.get(i).durationKey(), future.cause().getMessage());
            }
        }
        return true;
    }

    /**
     * 读取当前会话已下发帖子 ID 集合（{@code HKEYS community:feed:session:{session_id}}）。
     */
    public Set<Long> readSessionExposed(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return Collections.emptySet();
        }
        Set<String> fields = getHashKeys(PoolRedisKeys.sessionKey(sessionId));
        if (fields.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> out = new LinkedHashSet<>(fields.size());
        for (String field : fields) {
            try {
                long id = Long.parseLong(field.trim());
                if (id > 0) {
                    out.add(id);
                }
            } catch (NumberFormatException ignored) {
                // 跳过脏字段
            }
        }
        return out;
    }

    /**
     * 将本页下发帖子 ID 批量写入会话去重 Hash 并刷新过期时间。
     */
    public void recordSessionExposed(String sessionId, Collection<Long> postIds, Duration ttl) {
        if (sessionId == null || sessionId.isBlank() || postIds == null || postIds.isEmpty()) {
            return;
        }
        RedissonClient client = requireClient();
        String key = PoolRedisKeys.sessionKey(sessionId);
        Map<String, String> entries = new LinkedHashMap<>(postIds.size());
        for (Long postId : postIds) {
            if (postId != null && postId > 0) {
                entries.put(String.valueOf(postId), "1");
            }
        }
        if (entries.isEmpty()) {
            return;
        }
        RBatch batch = client.createBatch(BatchOptions.defaults());
        RMapAsync<String, String> map = batch.getMap(key, StringCodec.INSTANCE);
        map.putAllAsync(entries);
        if (ttl != null && !ttl.isZero() && !ttl.isNegative()) {
            map.expireAsync(ttl);
        }
        batch.execute();
    }

    /**
     * 清空指定会话的已下发记录（首页刷新重置）。
     */
    public void clearSessionExposed(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        RedissonClient client = requireClient();
        client.getKeys().delete(PoolRedisKeys.sessionKey(sessionId));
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
     * 单条当日浏览时长批写条目。
     */
    public record BrowseDurationWriteEntry(
            String durationKey,
            long seconds,
            long expireAtUnix,
            String tsKey,
            long nowUnix
    ) {
    }
}
