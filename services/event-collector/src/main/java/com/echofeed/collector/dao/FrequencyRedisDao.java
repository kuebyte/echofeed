package com.echofeed.collector.dao;

import com.echofeed.collector.exception.FrequencyRankingUnavailableException;
import com.echofeed.collector.manager.FrequencyUpdate;
import com.echofeed.collector.vo.FrequencyRankEntryVO;
import io.github.kuebyte.base.redis.LuaScriptExecutor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBatch;
import org.redisson.api.RFuture;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.client.protocol.ScoredEntry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 纯 Redisson（全局强制 {@link StringCodec#INSTANCE}）频控 Redis 数据访问层：
 * <ul>
 *     <li>通过 {@link LuaScriptExecutor} 加载外置脚本 {@code classpath:lua/frequency_increment.lua}，
 *         借助 {@link RBatch} Pipeline 批量下发 {@code evalShaAsync}，单次 RTT 完成整批原子累加与首次过期设置；</li>
 *     <li>若 Redis 触发 {@code NOSCRIPT} 脚本缓存未命中，自动重新加载 SHA1 并仅对受影响条目重试一次；</li>
 *     <li>严格校验 ZSET 排行榜返回值并按计数降序、同分按 ID 降序稳定排序。</li>
 * </ul>
 */
@Slf4j
public class FrequencyRedisDao {

    /**
     * 外置分钟级频控累加 Lua 脚本类路径
     */
    public static final String INCREMENT_SCRIPT_PATH = "lua/frequency_increment.lua";

    private static final double MAX_VALID_SCORE_EXCLUSIVE = Math.scalb(1.0d, 63);

    private final RedissonClient redissonClient;
    private final LuaScriptExecutor luaScriptExecutor;

    public FrequencyRedisDao(RedissonClient redissonClient, LuaScriptExecutor luaScriptExecutor) {
        this.redissonClient = Objects.requireNonNull(redissonClient, "redissonClient 不能为空");
        this.luaScriptExecutor = Objects.requireNonNull(luaScriptExecutor, "luaScriptExecutor 不能为空");
    }

    /**
     * 使用 Redisson {@link RBatch} Pipeline 批量执行外置 Lua {@code evalShaAsync} 原子累加计数。
     *
     * @param updates    已填充完整 Redis Key 的计数增量列表
     * @param ttlSeconds 分钟级 ZSET Key 过期秒数
     * @return 与入参顺序一一对应的累加结果列表（含单条成功计数或异常原因）
     */
    public List<IncrementResult> incrementBatch(List<FrequencyUpdate> updates, long ttlSeconds) {
        if (updates == null || updates.isEmpty()) {
            return Collections.emptyList();
        }
        long safeTtl = Math.max(1L, ttlSeconds);

        // 1. 预热外置 Lua 脚本 SHA1（已缓存时零网络开销）；若 SCRIPT LOAD 失败则整批标记失败交由上层 fail-open
        try {
            luaScriptExecutor.getOrLoadSha(INCREMENT_SCRIPT_PATH);
        } catch (RuntimeException ex) {
            return buildAllFailureResults(updates.size(), ex);
        }

        // 2. 通过 RBatch Pipeline 单次 RTT 批量执行 evalShaAsync
        List<IncrementResult> results = executeBatchIncrement(updates, safeTtl);

        // 3. 若命中 NOSCRIPT（例如 Redis 执行了 SCRIPT FLUSH），重载脚本后仅对失败条目重试一次
        List<Integer> noScriptIndexes = new ArrayList<>();
        List<FrequencyUpdate> retryUpdates = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            IncrementResult item = results.get(i);
            if (!item.success() && LuaScriptExecutor.isNoScriptException(item.error())) {
                noScriptIndexes.add(i);
                retryUpdates.add(updates.get(i));
            }
        }
        if (retryUpdates.isEmpty()) {
            return results;
        }

        log.warn("Redis 频控 Lua Pipeline 命中 NOSCRIPT，重新加载脚本并重试一次: count={}", retryUpdates.size());
        try {
            luaScriptExecutor.reloadScript(INCREMENT_SCRIPT_PATH);
        } catch (RuntimeException ex) {
            return results;
        }

        List<IncrementResult> retried = executeBatchIncrement(retryUpdates, safeTtl);
        List<IncrementResult> merged = new ArrayList<>(results);
        for (int i = 0; i < noScriptIndexes.size(); i++) {
            merged.set(noScriptIndexes.get(i), retried.get(i));
        }
        return merged;
    }

    /**
     * 按分数倒序读取指定分钟 ZSET 的 TopN 排行记录并执行完整性校验。
     *
     * @param key   完整 Redis ZSET Key（如 {@code collector:freq:uid:202612181530}）
     * @param limit 最大返回条数
     * @return 校验并稳定排序后的排行记录列表
     */
    public List<FrequencyRankEntryVO> queryTopN(String key, int limit) {
        if (key == null || key.isBlank() || limit <= 0) {
            throw new FrequencyRankingUnavailableException("频控排行榜查询参数无效");
        }
        try {
            RScoredSortedSet<String> sortedSet = redissonClient.getScoredSortedSet(key, StringCodec.INSTANCE);
            Collection<ScoredEntry<String>> entries = sortedSet.entryRangeReversed(0, limit - 1);
            return parseRankEntries(entries, limit);
        } catch (FrequencyRankingUnavailableException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("读取 Redis 频控 TopN 排行榜失败: key={}, err={}", key, ex.getMessage());
            throw new FrequencyRankingUnavailableException("频控排行榜读取失败", ex);
        }
    }

    /**
     * 校验 Redis ZSET 排行返回结果并按上报次数降序、同分按 ID 降序稳定排序。
     */
    public static List<FrequencyRankEntryVO> parseRankEntries(Collection<ScoredEntry<String>> rawEntries, int limit) {
        if (rawEntries == null || rawEntries.isEmpty()) {
            return Collections.emptyList();
        }
        if (rawEntries.size() > limit) {
            throw new FrequencyRankingUnavailableException("Redis 频控榜单返回条数超出上限");
        }

        List<FrequencyRankEntryVO> entries = new ArrayList<>(rawEntries.size());
        for (ScoredEntry<String> item : rawEntries) {
            if (item == null) {
                throw new FrequencyRankingUnavailableException("Redis 频控榜单包含空元素");
            }
            String id = item.getValue();
            Double score = item.getScore();
            if (id == null || id.isEmpty()
                    || score == null
                    || !Double.isFinite(score)
                    || score < 1.0d
                    || score >= MAX_VALID_SCORE_EXCLUSIVE
                    || Math.floor(score) != score) {
                throw new FrequencyRankingUnavailableException("Redis 频控榜单成员或分值非法");
            }
            entries.add(new FrequencyRankEntryVO(id, score.longValue()));
        }

        entries.sort(Comparator.comparingLong(FrequencyRankEntryVO::requestCount)
                .reversed()
                .thenComparing(FrequencyRankEntryVO::id, Comparator.reverseOrder()));

        if (entries.size() > limit) {
            return List.copyOf(entries.subList(0, limit));
        }
        return List.copyOf(entries);
    }

    private List<IncrementResult> executeBatchIncrement(List<FrequencyUpdate> updates, long safeTtl) {
        RBatch batch = redissonClient.createBatch();
        List<RFuture<Object>> futures = new ArrayList<>(updates.size());
        String ttlArg = String.valueOf(safeTtl);

        for (FrequencyUpdate update : updates) {
            RFuture<Object> future = luaScriptExecutor.evalShaInBatch(
                    batch,
                    INCREMENT_SCRIPT_PATH,
                    RScript.Mode.READ_WRITE,
                    RScript.ReturnType.INTEGER,
                    Collections.singletonList(update.key()),
                    update.member(),
                    String.valueOf(update.effectiveDelta()),
                    ttlArg
            );
            futures.add(future);
        }

        RuntimeException batchExecuteError = null;
        try {
            batch.execute();
        } catch (RuntimeException ex) {
            batchExecuteError = ex;
        }

        boolean anyCompleted = false;
        for (RFuture<Object> future : futures) {
            if (future != null && future.isDone()) {
                anyCompleted = true;
                break;
            }
        }
        if (batchExecuteError != null && !anyCompleted) {
            return buildAllFailureResults(updates.size(), batchExecuteError);
        }

        List<IncrementResult> results = new ArrayList<>(updates.size());
        for (RFuture<Object> future : futures) {
            if (future == null) {
                Throwable cause = batchExecuteError != null
                        ? batchExecuteError
                        : new IllegalStateException("Redisson RBatch 未返回有效 Future");
                results.add(IncrementResult.failure(cause));
            } else if (future.isSuccess()) {
                try {
                    results.add(IncrementResult.ok(toLong(future.getNow())));
                } catch (RuntimeException ex) {
                    results.add(IncrementResult.failure(ex));
                }
            } else {
                Throwable cause = future.cause() != null
                        ? future.cause()
                        : (batchExecuteError != null ? batchExecuteError : new IllegalStateException("Redis Lua Pipeline 执行失败"));
                results.add(IncrementResult.failure(cause));
            }
        }
        return results;
    }

    private static List<IncrementResult> buildAllFailureResults(int size, Throwable error) {
        List<IncrementResult> failed = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            failed.add(IncrementResult.failure(error));
        }
        return failed;
    }

    private static long toLong(Object value) {
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(value.toString().trim());
    }

    /**
     * 单条频控 Lua 累加结果。
     *
     * @param success      是否执行成功
     * @param currentCount 累加后的当前分钟计数（失败时为 0）
     * @param error        失败异常原因（成功时为 {@code null}）
     */
    public record IncrementResult(boolean success, long currentCount, Throwable error) {

        public static IncrementResult ok(long currentCount) {
            return new IncrementResult(true, currentCount, null);
        }

        public static IncrementResult failure(Throwable error) {
            return new IncrementResult(false, 0L, error);
        }
    }
}
