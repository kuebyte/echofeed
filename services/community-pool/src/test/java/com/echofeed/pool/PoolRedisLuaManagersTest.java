package com.echofeed.pool;

import io.github.kuebyte.base.redis.LuaScriptExecutor;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.manager.ForwardIndexCacheManager;
import com.echofeed.pool.manager.ForwardIndexCacheManager.HashFieldEntry;
import com.echofeed.pool.manager.ForwardIndexCacheManager.HashIncrEntry;
import com.echofeed.pool.manager.UserBehaviorCacheManager;
import com.echofeed.pool.manager.UserBehaviorCacheManager.BrowseDurationWriteEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.BatchOptions;
import org.redisson.api.RBatch;
import org.redisson.api.RFuture;
import org.redisson.api.RMapAsync;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证拆分后的 Redis 缓存管理器通过 {@link LuaScriptExecutor} 执行外置 Lua {@code evalSha} / {@code evalShaInBatch} Pipeline、
 * {@code NOSCRIPT} 自动重载重试、点赞原子钳制与批量浏览时长单 Pipeline 压缩 2N RTT。
 */
@ExtendWith(MockitoExtension.class)
class PoolRedisLuaManagersTest {

    @Mock
    private RedissonClient redissonClient;
    @Mock
    private LuaScriptExecutor luaScriptExecutor;

    @Test
    @SuppressWarnings("unchecked")
    void forwardCacheManagerShouldExecuteRepairViaEvalShaInBatchAndReloadOnNoScript() {
        RBatch firstBatch = mock(RBatch.class);
        RBatch retryBatch = mock(RBatch.class);
        RFuture<Long> failedFuture = mock(RFuture.class);
        RFuture<Long> okFuture = mock(RFuture.class);

        when(redissonClient.createBatch(any(BatchOptions.class))).thenReturn(firstBatch, retryBatch);
        when(luaScriptExecutor.<Long>evalShaInBatch(
                eq(firstBatch),
                eq(ForwardIndexCacheManager.LUA_FORWARD_REPAIR),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:post:101")),
                eq("1750000100"),
                eq("title"),
                eq("新标题"),
                eq("v")
        )).thenReturn(failedFuture);
        when(failedFuture.isSuccess()).thenReturn(false);
        when(failedFuture.cause()).thenReturn(new RuntimeException("NOSCRIPT No matching script"));

        when(luaScriptExecutor.<Long>evalShaInBatch(
                eq(retryBatch),
                eq(ForwardIndexCacheManager.LUA_FORWARD_REPAIR),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:post:101")),
                eq("1750000100"),
                eq("title"),
                eq("新标题"),
                eq("v")
        )).thenReturn(okFuture);
        when(okFuture.isSuccess()).thenReturn(true);

        ForwardIndexCacheManager manager = new ForwardIndexCacheManager(redissonClient, luaScriptExecutor);
        manager.batchRepairDiscoverSnapshots(Map.of(101L, List.of("1750000100", "title", "新标题", "v")));

        verify(firstBatch).execute();
        verify(luaScriptExecutor).reloadScript(ForwardIndexCacheManager.LUA_FORWARD_REPAIR);
        verify(retryBatch).execute();
    }

    @Test
    @SuppressWarnings("unchecked")
    void forwardCacheManagerShouldFlushTrackLikesAtomicallyWithClampFlagInSinglePipeline() {
        RBatch batch = mock(RBatch.class);
        RFuture<Long> f1 = mock(RFuture.class);
        RFuture<Long> f2 = mock(RFuture.class);
        when(f1.isSuccess()).thenReturn(true);
        when(f2.isSuccess()).thenReturn(true);

        when(redissonClient.createBatch(any(BatchOptions.class))).thenReturn(batch);
        when(luaScriptExecutor.<Long>evalShaInBatch(
                eq(batch),
                eq(ForwardIndexCacheManager.LUA_HASH_INCR),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:post:10")),
                eq(PoolRedisKeys.FIELD_REAL_LIKE_COUNT),
                eq("-3"),
                eq("1")
        )).thenReturn(f1);
        when(luaScriptExecutor.<Long>evalShaInBatch(
                eq(batch),
                eq(ForwardIndexCacheManager.LUA_HASH_INCR),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:post:20")),
                eq(PoolRedisKeys.FIELD_REAL_LIKE_COUNT),
                eq("2"),
                eq("1")
        )).thenReturn(f2);

        ForwardIndexCacheManager manager = new ForwardIndexCacheManager(redissonClient, luaScriptExecutor);
        manager.flushTrackLikes(Map.of(10L, -3, 20L, 2));

        // 2 条点赞增量合并在 1 次 Pipeline 内执行，带下限 0 原子钳制标志 "1"，零额外 hSet RTT
        verify(batch, times(1)).execute();
    }

    @Test
    @SuppressWarnings("unchecked")
    void forwardCacheManagerShouldFlushReportStatsAndReturnExistingPostIdSet() {
        RBatch statsBatch = mock(RBatch.class);
        RFuture<Long> incrFuture = mock(RFuture.class);
        when(incrFuture.isSuccess()).thenReturn(true);
        RMapAsync<String, String> clickMap = mock(RMapAsync.class);

        when(redissonClient.createBatch(any(BatchOptions.class))).thenReturn(statsBatch);
        when(luaScriptExecutor.<Long>evalShaInBatch(
                eq(statsBatch),
                eq(ForwardIndexCacheManager.LUA_HASH_INCR),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:post:101")),
                eq("exposure_count"),
                eq("2"),
                eq("0")
        )).thenReturn(incrFuture);
        when(statsBatch.<String, String>getMap("community:post:click:888", StringCodec.INSTANCE)).thenReturn(clickMap);

        ForwardIndexCacheManager manager = new ForwardIndexCacheManager(redissonClient, luaScriptExecutor);
        manager.flushReportStats(
                List.of(new HashIncrEntry("community:post:101", "exposure_count", 2L)),
                List.of(new HashFieldEntry("community:post:click:888", "101", "1"))
        );
        verify(clickMap).fastPutAsync("101", "1");
        verify(statsBatch).execute();

        // 验证 batchExistingPostIds 返回 Set<Long> 且严格检查 isSuccess()
        RBatch existsBatch = mock(RBatch.class);
        RMapAsync<String, String> m1 = mock(RMapAsync.class);
        RMapAsync<String, String> m2 = mock(RMapAsync.class);
        RFuture<Boolean> ex1 = mock(RFuture.class);
        RFuture<Boolean> ex2 = mock(RFuture.class);
        when(ex1.isSuccess()).thenReturn(true);
        when(ex1.getNow()).thenReturn(true);
        when(ex2.isSuccess()).thenReturn(true);
        when(ex2.getNow()).thenReturn(false);

        when(redissonClient.createBatch(any(BatchOptions.class))).thenReturn(existsBatch);
        when(existsBatch.<String, String>getMap("community:post:1", StringCodec.INSTANCE)).thenReturn(m1);
        when(existsBatch.<String, String>getMap("community:post:2", StringCodec.INSTANCE)).thenReturn(m2);
        when(m1.containsKeyAsync("status")).thenReturn(ex1);
        when(m2.containsKeyAsync("status")).thenReturn(ex2);

        Set<Long> alive = manager.batchExistingPostIds(List.of(1L, 2L), "status");
        assertThat(alive).containsExactly(1L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void userBehaviorCacheManagerShouldBatchBrowseDurationAndTsInSinglePipeline() {
        RBatch batch = mock(RBatch.class);
        RFuture<Long> f1 = mock(RFuture.class);
        RFuture<Long> f2 = mock(RFuture.class);
        when(f1.isSuccess()).thenReturn(true);
        when(f2.isSuccess()).thenReturn(true);

        when(redissonClient.createBatch(any(BatchOptions.class))).thenReturn(batch);
        when(luaScriptExecutor.<Long>evalShaInBatch(
                eq(batch),
                eq(UserBehaviorCacheManager.LUA_BROWSE_DURATION),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:browse_duration:featured:1:20261219", "community:browse_duration_ts:featured:1:20261219")),
                eq("30"),
                eq("1797696000"),
                eq("1797650000")
        )).thenReturn(f1);
        when(luaScriptExecutor.<Long>evalShaInBatch(
                eq(batch),
                eq(UserBehaviorCacheManager.LUA_BROWSE_DURATION),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("community:browse_duration:featured:2:20261219", "community:browse_duration_ts:featured:2:20261219")),
                eq("45"),
                eq("1797696000"),
                eq("1797650000")
        )).thenReturn(f2);

        UserBehaviorCacheManager manager = new UserBehaviorCacheManager(redissonClient, luaScriptExecutor);
        manager.batchIncrBrowseDurationAndTs(List.of(
                new BrowseDurationWriteEntry(
                        "community:browse_duration:featured:1:20261219", 30L, 1797696000L,
                        "community:browse_duration_ts:featured:1:20261219", 1797650000L),
                new BrowseDurationWriteEntry(
                        "community:browse_duration:featured:2:20261219", 45L, 1797696000L,
                        "community:browse_duration_ts:featured:2:20261219", 1797650000L)
        ));

        // 2 个用户的 duration + ts 共 4 个键写入被压缩为 1 次 Pipeline RTT
        verify(batch, times(1)).execute();

        // 单条写入也统一走 LuaScriptExecutor.evalSha
        manager.incrBrowseDurationAndTs("dur-key", 15L, 1797696000L, "ts-key", 1797650000L);
        verify(luaScriptExecutor).evalSha(
                eq(UserBehaviorCacheManager.LUA_BROWSE_DURATION),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                eq(List.of("dur-key", "ts-key")),
                eq("15"),
                eq("1797696000"),
                eq("1797650000")
        );
    }
}
