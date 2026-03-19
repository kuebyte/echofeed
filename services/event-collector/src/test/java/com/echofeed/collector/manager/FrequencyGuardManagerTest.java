package com.echofeed.collector.manager;

import com.echofeed.collector.config.DynamicCollectorConfigService;
import com.echofeed.collector.config.EventCollectorProperties;
import com.echofeed.collector.dao.FrequencyRedisDao;
import com.echofeed.collector.enums.FrequencyDimension;
import com.echofeed.collector.exception.FrequencyRankingUnavailableException;
import com.echofeed.collector.metrics.CollectorMetrics;
import com.echofeed.collector.vo.FrequencyRankEntryVO;
import io.github.kuebyte.base.redis.LuaScriptExecutor;
import io.github.kuebyte.base.security.context.ContextPropagatingTaskDecorator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBatch;
import org.redisson.api.RFuture;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.client.protocol.ScoredEntry;
import org.slf4j.MDC;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link FrequencyRedisDao} 与 {@link FrequencyGuardManager} 单元测试：
 * 覆盖外置 Lua 脚本 {@code evalShaAsync} + {@code RBatch} Pipeline、NOSCRIPT 重载重试、
 * Top500 ZSET 校验排序、上下文传播及停机前优雅排空刷盘（零丢计数）。
 */
class FrequencyGuardManagerTest {

    private static final String SCRIPT_SHA = "1111111111111111111111111111111111111111";
    private static final String RELOADED_SHA = "2222222222222222222222222222222222222222";

    @Test
    @SuppressWarnings("unchecked")
    void shouldExecuteExternalLuaViaRBatchPipelineEnforceLimitsWhitelistAndFailOpen() {
        RedissonClient redisson = mock(RedissonClient.class);
        RScript topScript = mock(RScript.class);
        when(redisson.getScript(StringCodec.INSTANCE)).thenReturn(topScript);
        when(topScript.scriptLoad(anyString())).thenReturn(SCRIPT_SHA);

        Map<String, Long> counters = new ConcurrentHashMap<>();
        AtomicInteger batchExecutions = new AtomicInteger(0);

        when(redisson.createBatch()).thenAnswer(inv -> {
            RBatch batch = mock(RBatch.class);
            RScript batchScript = mock(RScript.class);
            when(batch.getScript(StringCodec.INSTANCE)).thenReturn(batchScript);

            List<Runnable> pendingOps = new ArrayList<>();
            when(batchScript.evalShaAsync(
                    eq(RScript.Mode.READ_WRITE),
                    eq(SCRIPT_SHA),
                    eq(RScript.ReturnType.INTEGER),
                    anyList(),
                    any(), any(), any()
            )).thenAnswer(evalInv -> {
                List<Object> keys = evalInv.getArgument(3);
                String member = evalInv.getArgument(4).toString();
                long delta = Long.parseLong(evalInv.getArgument(5).toString());
                String ttl = evalInv.getArgument(6).toString();
                assertThat(ttl).isEqualTo("86400");

                RFuture<Object> future = mock(RFuture.class);
                pendingOps.add(() -> {
                    long updated = counters.merge(keys.get(0) + "|" + member, delta, Long::sum);
                    when(future.isDone()).thenReturn(true);
                    when(future.isSuccess()).thenReturn(true);
                    when(future.getNow()).thenReturn(updated);
                });
                return future;
            });

            when(batch.execute()).thenAnswer(execInv -> {
                batchExecutions.incrementAndGet();
                pendingOps.forEach(Runnable::run);
                return null;
            });
            return batch;
        });

        LuaScriptExecutor luaScriptExecutor = new LuaScriptExecutor(redisson);
        // 确认外置 Lua 脚本真实加载自 classpath:lua/frequency_increment.lua
        assertThat(luaScriptExecutor.getScriptContent(FrequencyRedisDao.INCREMENT_SCRIPT_PATH))
                .contains("ZINCRBY", "KEYS[1]", "EXPIRE");

        FrequencyRedisDao redisDao = new FrequencyRedisDao(redisson, luaScriptExecutor);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        EventCollectorProperties props = new EventCollectorProperties();
        DynamicCollectorConfigService configService = DynamicCollectorConfigService.withDefaults(props);

        try (FrequencyGuardManager manager = new FrequencyGuardManager(
                redisDao, props, configService, new CollectorMetrics(meterRegistry), newVirtualExecutor())) {
            assertThat(manager.keyFor("202612182030", FrequencyDimension.UID))
                    .isEqualTo("collector:freq:uid:202612182030");
            assertThat(manager.keyFor("202612182030", FrequencyDimension.DEVICE_ID))
                    .isEqualTo("collector:freq:device:202612182030");

            FrequencyGuardLimits limits = new FrequencyGuardLimits(2L, 3L, List.of("500001"));
            List<FrequencyUpdate> userUpdates = List.of(
                    new FrequencyUpdate(FrequencyDimension.UID, "202612182030", "collector:freq:uid:202612182030", "200002", 1L),
                    new FrequencyUpdate(FrequencyDimension.DEVICE_ID, "202612182030", "collector:freq:device:202612182030", "dev_1", 1L)
            );

            // 前两次放行（每次 2 条更新仅消耗 1 次 Pipeline RTT）
            assertThat(manager.checkAndIncrement(userUpdates, limits).allowed()).isTrue();
            assertThat(manager.checkAndIncrement(userUpdates, limits).allowed()).isTrue();
            assertThat(batchExecutions.get()).isEqualTo(2);

            // 第 3 次 UID 计数达到 3 > 2 -> 触发拦截
            FrequencyGuardDecision blocked = manager.checkAndIncrement(userUpdates, limits);
            assertThat(blocked.allowed()).isFalse();
            assertThat(blocked.exceededDimension()).isEqualTo(FrequencyDimension.UID);
            assertThat(blocked.member()).isEqualTo("200002");
            assertThat(blocked.currentCount()).isEqualTo(3L);
            assertThat(blocked.limit()).isEqualTo(2L);

            // 白名单 UID 即使超过上限也仅计数不拦截
            List<FrequencyUpdate> whitelistUpdates = List.of(
                    new FrequencyUpdate(FrequencyDimension.UID, "202612182030", "collector:freq:uid:202612182030", "500001", 10L),
                    new FrequencyUpdate(FrequencyDimension.DEVICE_ID, "202612182030", "collector:freq:device:202612182030", "dev_wl", 10L)
            );
            assertThat(manager.checkAndIncrement(whitelistUpdates, limits).allowed()).isTrue();
            assertThat(counters.get("collector:freq:uid:202612182030|500001")).isEqualTo(10L);

            // Redis Pipeline 故障时必须按 fail-open 放行
            when(redisson.createBatch()).thenAnswer(inv -> {
                RBatch failedBatch = mock(RBatch.class);
                RScript failedScript = mock(RScript.class);
                when(failedBatch.getScript(StringCodec.INSTANCE)).thenReturn(failedScript);
                RFuture<Object> failedFuture = mock(RFuture.class);
                when(failedFuture.isDone()).thenReturn(false);
                when(failedScript.evalShaAsync(any(), anyString(), any(), anyList(), any(), any(), any()))
                        .thenReturn(failedFuture);
                when(failedBatch.execute()).thenThrow(new RuntimeException("redis connection reset"));
                return failedBatch;
            });
            assertThat(manager.checkAndIncrement(userUpdates, limits).allowed()).isTrue();

            // 确认从未调用内联源码 eval
            verify(topScript, never()).eval(any(), anyString(), any(), anyList(), any());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReloadLuaScriptAndRetryOnceWhenPipelineHitsNoScript() {
        RedissonClient redisson = mock(RedissonClient.class);
        RScript topScript = mock(RScript.class);
        when(redisson.getScript(StringCodec.INSTANCE)).thenReturn(topScript);
        when(topScript.scriptLoad(anyString())).thenReturn(SCRIPT_SHA, RELOADED_SHA);

        AtomicInteger attempt = new AtomicInteger(0);
        when(redisson.createBatch()).thenAnswer(inv -> {
            int round = attempt.incrementAndGet();
            RBatch batch = mock(RBatch.class);
            RScript batchScript = mock(RScript.class);
            when(batch.getScript(StringCodec.INSTANCE)).thenReturn(batchScript);

            RFuture<Object> future = mock(RFuture.class);
            if (round == 1) {
                when(batchScript.evalShaAsync(eq(RScript.Mode.READ_WRITE), eq(SCRIPT_SHA),
                        eq(RScript.ReturnType.INTEGER), anyList(), any(), any(), any()))
                        .thenReturn(future);
                when(future.isDone()).thenReturn(true);
                when(future.isSuccess()).thenReturn(false);
                when(future.cause()).thenReturn(new RuntimeException("NOSCRIPT No matching script"));
            } else {
                when(batchScript.evalShaAsync(eq(RScript.Mode.READ_WRITE), eq(RELOADED_SHA),
                        eq(RScript.ReturnType.INTEGER), anyList(), any(), any(), any()))
                        .thenReturn(future);
                when(future.isDone()).thenReturn(true);
                when(future.isSuccess()).thenReturn(true);
                when(future.getNow()).thenReturn(7L);
            }
            return batch;
        });

        FrequencyRedisDao dao = new FrequencyRedisDao(redisson, new LuaScriptExecutor(redisson));
        List<FrequencyRedisDao.IncrementResult> results = dao.incrementBatch(List.of(
                new FrequencyUpdate(FrequencyDimension.UID, "202612182030", "collector:freq:uid:202612182030", "1001", 2L)
        ), 86400L);

        assertThat(attempt.get()).isEqualTo(2);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).success()).isTrue();
        assertThat(results.get(0).currentCount()).isEqualTo(7L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReadAndSortTop500FromZSetAndRejectCorruptReplies() {
        RedissonClient redisson = mock(RedissonClient.class);
        RScoredSortedSet<String> sortedSet = mock(RScoredSortedSet.class);
        when(redisson.<String>getScoredSortedSet("collector:freq:uid:202612182030", StringCodec.INSTANCE))
                .thenReturn(sortedSet);

        when(sortedSet.entryRangeReversed(0, 499)).thenReturn(List.of(
                new ScoredEntry<>(5.0d, "10001"),
                new ScoredEntry<>(12.0d, "9007199254740993"),
                new ScoredEntry<>(5.0d, "10008")
        ));

        EventCollectorProperties props = new EventCollectorProperties();
        StandardEnvironment environment = new StandardEnvironment();
        DynamicCollectorConfigService configService = new DynamicCollectorConfigService(environment, props, null);
        FrequencyRedisDao dao = new FrequencyRedisDao(redisson, new LuaScriptExecutor(redisson));

        try (FrequencyGuardManager manager = new FrequencyGuardManager(
                dao, props, configService, new CollectorMetrics(new SimpleMeterRegistry()), newVirtualExecutor())) {
            List<FrequencyRankEntryVO> ranking = manager.top500("202612182030", FrequencyDimension.UID);
            assertThat(ranking).containsExactly(
                    new FrequencyRankEntryVO("9007199254740993", 12L),
                    new FrequencyRankEntryVO("10008", 5L),
                    new FrequencyRankEntryVO("10001", 5L)
            );

            // 动态热更新 top_limit=100 后立即按 0..99 读取 ZSET
            when(sortedSet.entryRangeReversed(0, 99)).thenReturn(List.of(
                    new ScoredEntry<>(12.0d, "9007199254740993")
            ));
            environment.getPropertySources().addFirst(new MapPropertySource("dcc-freq-test", Map.of(
                    "echofeed.dcc.collector.frequency_guard.top_limit", 100
            )));
            configService.onApplicationEvent(new EnvironmentChangeEvent(Set.of(
                    "echofeed.dcc.collector.frequency_guard.top_limit"
            )));
            assertThat(manager.top500("202612182030", FrequencyDimension.UID))
                    .containsExactly(new FrequencyRankEntryVO("9007199254740993", 12L));

            // 非整数分值应判定为脏数据抛出不可用异常
            when(sortedSet.entryRangeReversed(anyInt(), anyInt())).thenReturn(List.of(
                    new ScoredEntry<>(3.5d, "10001")
            ));
            assertThatThrownBy(() -> manager.top500("202612182030", FrequencyDimension.UID))
                    .isInstanceOf(FrequencyRankingUnavailableException.class);
        }
    }

    @Test
    void shouldPropagateMdcAndDrainAllQueuedCountsOnGracefulShutdownWithoutDataLoss() throws Exception {
        // 1. 验证托管虚拟线程执行器传播 MDC 上下文并完成异步 Pipeline 刷盘
        FrequencyRedisDao mockDao = mock(FrequencyRedisDao.class);
        CountDownLatch asyncDone = new CountDownLatch(1);
        AtomicReference<String> capturedTraceInWorker = new AtomicReference<>();

        when(mockDao.incrementBatch(anyList(), eq(86400L))).thenAnswer(inv -> {
            List<FrequencyUpdate> batch = inv.getArgument(0);
            capturedTraceInWorker.set(MDC.get("traceId"));
            asyncDone.countDown();
            return batch.stream().map(u -> FrequencyRedisDao.IncrementResult.ok(u.effectiveDelta())).toList();
        });

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        try (FrequencyGuardManager manager = new FrequencyGuardManager(
                mockDao, new EventCollectorProperties(), null, new CollectorMetrics(meterRegistry), newVirtualExecutor())) {
            manager.start();
            assertThat(manager.isRunning()).isTrue();
            MDC.put("traceId", "trace-mdc-999");
            try {
                manager.submit(List.of(new FrequencyUpdate(
                        FrequencyDimension.DEVICE_ID,
                        "202612182030",
                        "collector:freq:device:202612182030",
                        "dev_async",
                        2L
                )));
            } finally {
                MDC.clear();
            }
            assertThat(asyncDone.await(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(capturedTraceInWorker.get()).isEqualTo("trace-mdc-999");
        assertThat(meterRegistry.get("collector_frequency_updates_total")
                .tag("dimension", "device_id")
                .tag("mode", "observe")
                .counter().count()).isEqualTo(2.0d);

        // 2. 验证优雅停机前排空队列（绝不调用 queue.clear() 丢计数）：使用延迟触发执行器模拟队列积压
        FrequencyRedisDao drainDao = mock(FrequencyRedisDao.class);
        Map<String, Long> flushedTotals = new ConcurrentHashMap<>();
        when(drainDao.incrementBatch(anyList(), eq(86400L))).thenAnswer(inv -> {
            List<FrequencyUpdate> batch = inv.getArgument(0);
            List<FrequencyRedisDao.IncrementResult> results = new ArrayList<>(batch.size());
            for (FrequencyUpdate u : batch) {
                long total = flushedTotals.merge(u.member(), u.effectiveDelta(), Long::sum);
                results.add(FrequencyRedisDao.IncrementResult.ok(total));
            }
            return results;
        });

        // 模拟后台执行器尚未消费到队列积压（仅挂起第一次任务），停机时必须由 drainAndShutdown 完整刷盘
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        SimpleAsyncTaskExecutor realExecutor = newVirtualExecutor();
        AsyncTaskExecutor gatedExecutor = new AsyncTaskExecutor() {
            private final AtomicInteger calls = new AtomicInteger(0);

            @Override
            public void execute(Runnable task) {
                if (calls.incrementAndGet() == 1) {
                    realExecutor.execute(() -> {
                        workerStarted.countDown();
                        try {
                            releaseWorker.await(2, TimeUnit.SECONDS);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                        task.run();
                    });
                } else {
                    realExecutor.execute(task);
                }
            }
        };

        SimpleMeterRegistry drainMeters = new SimpleMeterRegistry();
        FrequencyGuardManager drainManager = new FrequencyGuardManager(
                drainDao, new EventCollectorProperties(), null, new CollectorMetrics(drainMeters), gatedExecutor);
        drainManager.start();
        drainManager.submit(List.of(
                new FrequencyUpdate(FrequencyDimension.UID, "202612182030", "collector:freq:uid:202612182030", "u1", 3L),
                new FrequencyUpdate(FrequencyDimension.UID, "202612182030", "collector:freq:uid:202612182030", "u1", 4L),
                new FrequencyUpdate(FrequencyDimension.DEVICE_ID, "202612182030", "collector:freq:device:202612182030", "d1", 5L)
        ));
        assertThat(workerStarted.await(5, TimeUnit.SECONDS)).isTrue();
        // 队列中仍有积压时触发优雅停机并释放门闩
        releaseWorker.countDown();
        drainManager.stop();

        assertThat(drainManager.isRunning()).isFalse();
        assertThat(drainManager.pendingSize()).isZero();
        assertThat(flushedTotals.get("u1")).isEqualTo(7L);
        assertThat(flushedTotals.get("d1")).isEqualTo(5L);
        verify(drainDao, atLeastOnce()).incrementBatch(anyList(), eq(86400L));

        // 停机后不再接收新计数
        drainManager.submit(List.of(
                new FrequencyUpdate(FrequencyDimension.UID, "202612182030", "collector:freq:uid:202612182030", "u_after", 1L)
        ));
        assertThat(drainManager.pendingSize()).isZero();
        assertThat(flushedTotals).doesNotContainKey("u_after");
    }

    private static SimpleAsyncTaskExecutor newVirtualExecutor() {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("test-freq-");
        executor.setVirtualThreads(true);
        executor.setTaskDecorator(new ContextPropagatingTaskDecorator());
        return executor;
    }
}
