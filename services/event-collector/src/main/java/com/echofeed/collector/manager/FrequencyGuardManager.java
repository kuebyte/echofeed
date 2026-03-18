package com.echofeed.collector.manager;

import com.echofeed.collector.config.DynamicCollectorConfigService;
import com.echofeed.collector.config.EventCollectorProperties;
import com.echofeed.collector.constant.FrequencyTimeWindow;
import com.echofeed.collector.dao.FrequencyRedisDao;
import com.echofeed.collector.enums.FrequencyDimension;
import com.echofeed.collector.exception.FrequencyRankingUnavailableException;
import com.echofeed.collector.metrics.CollectorMetrics;
import com.echofeed.collector.vo.FrequencyRankEntryVO;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.task.AsyncTaskExecutor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 分钟级频控编排管理器（基于 {@link FrequencyRedisDao} 外置 Lua Pipeline 与 Spring 托管异步执行器）：
 * <ul>
 *     <li>拦截模式（{@code enforce=true}）：通过单次 {@code RBatch} Pipeline 同步执行外置 Lua {@code evalShaAsync} 校验阈值，
 *         白名单 UID 仅计数不拦截，Redis 异常时按 fail-open 放行；</li>
 *     <li>观测模式（{@code enforce=false}）：将计数增量写入有界队列，交由挂载 {@code ContextPropagatingTaskDecorator} 的
 *         Spring 托管异步执行器按批次合并后走 Pipeline 刷盘，绝不阻塞 HTTP 上报热路径；</li>
 *     <li>优雅停机（{@link SmartLifecycle} + {@link PreDestroy}）：先停止接收新入队并等待在途任务结束，
 *         随后将队列剩余全部计数按 Pipeline 完整排空刷盘，彻底杜绝停机丢失频控计数。</li>
 * </ul>
 */
@Slf4j
public class FrequencyGuardManager implements FrequencyMonitoringStore, SmartLifecycle {

    private final FrequencyRedisDao redisDao;
    private final EventCollectorProperties properties;
    private final DynamicCollectorConfigService dynamicConfigService;
    private final CollectorMetrics metrics;
    private final AsyncTaskExecutor asyncTaskExecutor;

    private final String uidKeyPrefix;
    private final String deviceKeyPrefix;
    private final long ttlSeconds;
    private final int staticTopLimit;
    private final int drainBatchSize;
    private final long shutdownDrainTimeoutMs;

    private final BlockingQueue<FrequencyUpdate> pendingQueue;
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicBoolean lifecycleRunning = new AtomicBoolean(false);
    private final AtomicBoolean workerActive = new AtomicBoolean(false);
    private final AtomicBoolean shutdownExecuted = new AtomicBoolean(false);
    private final ReentrantLock stateLock = new ReentrantLock();
    private final Condition idleCondition = stateLock.newCondition();

    public FrequencyGuardManager(
            FrequencyRedisDao redisDao,
            EventCollectorProperties properties,
            DynamicCollectorConfigService dynamicConfigService,
            CollectorMetrics metrics,
            AsyncTaskExecutor asyncTaskExecutor
    ) {
        this.redisDao = Objects.requireNonNull(redisDao, "redisDao 不能为空");
        this.properties = properties != null ? properties : new EventCollectorProperties();
        this.dynamicConfigService = dynamicConfigService;
        this.metrics = metrics != null ? metrics : new CollectorMetrics(null);
        this.asyncTaskExecutor = Objects.requireNonNull(asyncTaskExecutor, "asyncTaskExecutor 不能为空");

        EventCollectorProperties.MarkingFrequency freqProps = this.properties.getMarkingFrequency();
        this.uidKeyPrefix = freqProps.effectiveUidKeyPrefix();
        this.deviceKeyPrefix = freqProps.effectiveDeviceKeyPrefix();
        this.ttlSeconds = freqProps.effectiveKeyTtlSeconds();
        this.staticTopLimit = freqProps.effectiveTopLimit();
        this.drainBatchSize = freqProps.effectiveDrainBatchSize();
        this.shutdownDrainTimeoutMs = freqProps.effectiveShutdownDrainTimeoutMs();

        int capacity = Math.max(1, freqProps.getQueueCapacity());
        this.pendingQueue = new ArrayBlockingQueue<>(capacity);

        log.info("分钟级频控管理器已启用: queueCapacity={}, drainBatchSize={}, uidPrefix={}, devicePrefix={}, ttlSec={}, topLimit={}",
                capacity, drainBatchSize, uidKeyPrefix, deviceKeyPrefix, ttlSeconds, staticTopLimit);
    }

    @Override
    public String keyFor(String minute, FrequencyDimension dimension) {
        if (dimension == FrequencyDimension.UID) {
            return FrequencyTimeWindow.minuteKeyWithPrefix(uidKeyPrefix, minute, dimension);
        }
        return FrequencyTimeWindow.minuteKeyWithPrefix(deviceKeyPrefix, minute, dimension);
    }

    @Override
    public void submit(List<FrequencyUpdate> updates) {
        if (updates == null || updates.isEmpty() || !accepting.get()) {
            return;
        }
        int enqueued = 0;
        int dropped = 0;
        for (FrequencyUpdate update : updates) {
            if (update == null) {
                continue;
            }
            if (pendingQueue.offer(normalizeUpdate(update))) {
                enqueued++;
            } else {
                dropped++;
            }
        }
        if (dropped > 0) {
            metrics.recordFrequencyQueueDropped(dropped);
            log.warn("频控异步队列已满，丢弃部分计数更新: dropped={}", dropped);
        }
        if (enqueued > 0) {
            scheduleDrainIfIdle();
        }
    }

    @Override
    public FrequencyGuardDecision checkAndIncrement(List<FrequencyUpdate> updates, FrequencyGuardLimits limits) {
        if (updates == null || updates.isEmpty()) {
            return FrequencyGuardDecision.allow();
        }
        FrequencyGuardLimits effectiveLimits = limits != null
                ? limits
                : new FrequencyGuardLimits(0L, 0L, Collections.emptyList());

        List<FrequencyUpdate> normalizedUpdates = new ArrayList<>(updates.size());
        boolean uidWhitelisted = false;
        for (FrequencyUpdate update : updates) {
            if (update == null) {
                continue;
            }
            FrequencyUpdate normalized = normalizeUpdate(update);
            normalizedUpdates.add(normalized);
            if (normalized.dimension() == FrequencyDimension.UID
                    && effectiveLimits.whitelistUids().contains(normalized.member())) {
                uidWhitelisted = true;
            }
        }
        if (normalizedUpdates.isEmpty()) {
            return FrequencyGuardDecision.allow();
        }

        // 单次 RBatch Pipeline 批量执行外置 Lua evalShaAsync，按请求内原始顺序判定是否超限
        List<FrequencyRedisDao.IncrementResult> results = redisDao.incrementBatch(normalizedUpdates, ttlSeconds);
        FrequencyGuardDecision decision = FrequencyGuardDecision.allow();
        for (int i = 0; i < normalizedUpdates.size(); i++) {
            FrequencyUpdate update = normalizedUpdates.get(i);
            FrequencyRedisDao.IncrementResult result = i < results.size()
                    ? results.get(i)
                    : FrequencyRedisDao.IncrementResult.failure(new IllegalStateException("Pipeline 返回结果条数不足"));
            if (!result.success()) {
                log.warn("频控拦截 Redis Pipeline 校验失败，按 fail-open 放行: key={}, member={}, err={}",
                        update.key(), update.member(),
                        result.error() != null ? result.error().getMessage() : "unknown");
                continue;
            }
            metrics.recordFrequencyUpdate(update.dimension(), true, update.effectiveDelta());

            if (uidWhitelisted || !decision.allowed()) {
                continue;
            }
            long limit = (update.dimension() == FrequencyDimension.UID)
                    ? effectiveLimits.maxEventsPerMinute()
                    : effectiveLimits.maxDeviceEventsPerMinute();
            if (limit > 0L && result.currentCount() > limit) {
                decision = FrequencyGuardDecision.block(
                        update.dimension(),
                        update.member(),
                        result.currentCount(),
                        limit
                );
            }
        }
        return decision;
    }

    @Override
    public List<FrequencyRankEntryVO> top500(String minute, FrequencyDimension dimension) {
        if (dimension == null) {
            throw new FrequencyRankingUnavailableException("频控榜单查询维度不能为空");
        }
        int limit = resolveTopLimit();
        String key = keyFor(minute, dimension);
        return redisDao.queryTopN(key, limit);
    }

    @Override
    public void start() {
        accepting.set(true);
        lifecycleRunning.set(true);
    }

    @Override
    public void stop() {
        drainAndShutdown();
    }

    @Override
    public void stop(Runnable callback) {
        try {
            drainAndShutdown();
        } finally {
            if (callback != null) {
                callback.run();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return lifecycleRunning.get();
    }

    @Override
    public int getPhase() {
        // 晚于 Web 容器停止接入新请求、早于底层 RedissonClient 销毁，确保排空刷盘时 Redis 连接仍可用
        return Integer.MAX_VALUE - 1000;
    }

    @PreDestroy
    @Override
    public void close() {
        drainAndShutdown();
    }

    /**
     * 执行停机前优雅排空刷盘：停止接收新计数、等待在途异步任务结束，随后将队列残留计数按 Pipeline 全部写入 Redis。
     */
    public void drainAndShutdown() {
        if (!shutdownExecuted.compareAndSet(false, true)) {
            return;
        }
        accepting.set(false);
        lifecycleRunning.set(false);
        try {
            awaitWorkerIdle(shutdownDrainTimeoutMs);
            int remainingMerged = drainQueueToRedis();
            if (remainingMerged > 0) {
                log.info("频控管理器停机前排空刷盘完成: flushedEntries={}", remainingMerged);
            }
        } catch (Exception ex) {
            log.warn("频控管理器停机排空刷盘异常: {}", ex.getMessage());
        }
    }

    /**
     * 返回当前异步队列中尚未刷盘的计数条目数（供监控或单元测试验证排空效果）。
     */
    public int pendingSize() {
        return pendingQueue.size();
    }

    private void scheduleDrainIfIdle() {
        if (!workerActive.compareAndSet(false, true)) {
            return;
        }
        try {
            asyncTaskExecutor.execute(this::runDrainPass);
        } catch (RuntimeException ex) {
            markWorkerIdle();
            log.warn("向 Spring 托管执行器提交频控刷盘任务失败，残留计数将在后续批次或停机排空时写入: {}", ex.getMessage());
        }
    }

    private void runDrainPass() {
        try {
            drainQueueToRedis();
        } catch (Exception ex) {
            log.error("频控异步刷盘任务执行异常: {}", ex.getMessage(), ex);
        } finally {
            markWorkerIdle();
            // 防护释放状态与并发入队之间的边界竞态：若仍在运行且队列非空，补发一次刷盘任务
            if (accepting.get() && !pendingQueue.isEmpty()) {
                scheduleDrainIfIdle();
            }
        }
    }

    private void markWorkerIdle() {
        stateLock.lock();
        try {
            workerActive.set(false);
            idleCondition.signalAll();
        } finally {
            stateLock.unlock();
        }
    }

    private void awaitWorkerIdle(long timeoutMs) {
        long remainingNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMs));
        stateLock.lock();
        try {
            while (workerActive.get() && remainingNanos > 0L) {
                remainingNanos = idleCondition.awaitNanos(remainingNanos);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            stateLock.unlock();
        }
    }

    private int drainQueueToRedis() {
        int totalMergedFlushed = 0;
        List<FrequencyUpdate> rawBatch = new ArrayList<>(drainBatchSize);
        while (pendingQueue.drainTo(rawBatch, drainBatchSize) > 0) {
            List<FrequencyUpdate> merged = mergeBatchUpdates(rawBatch);
            rawBatch.clear();
            flushBatchToRedis(merged);
            totalMergedFlushed += merged.size();
        }
        return totalMergedFlushed;
    }

    private void flushBatchToRedis(List<FrequencyUpdate> batch) {
        if (batch == null || batch.isEmpty()) {
            return;
        }
        List<FrequencyRedisDao.IncrementResult> results = redisDao.incrementBatch(batch, ttlSeconds);
        int failed = 0;
        for (int i = 0; i < batch.size(); i++) {
            FrequencyUpdate update = batch.get(i);
            FrequencyRedisDao.IncrementResult result = i < results.size()
                    ? results.get(i)
                    : FrequencyRedisDao.IncrementResult.failure(new IllegalStateException("Pipeline 返回结果缺失"));
            if (result.success()) {
                metrics.recordFrequencyUpdate(update.dimension(), false, update.effectiveDelta());
            } else {
                failed++;
            }
        }
        if (failed > 0) {
            log.warn("频控异步 Pipeline 刷盘存在失败条目: failed={}, total={}", failed, batch.size());
        }
    }

    /**
     * 合并同批次内指向相同 (dimension, minute, key, member) 的计数增量，进一步压缩 Redis Pipeline 命令数。
     */
    private static List<FrequencyUpdate> mergeBatchUpdates(List<FrequencyUpdate> rawBatch) {
        if (rawBatch.size() <= 1) {
            return List.copyOf(rawBatch);
        }
        Map<MergeKey, FrequencyUpdate> merged = new LinkedHashMap<>(rawBatch.size());
        for (FrequencyUpdate update : rawBatch) {
            MergeKey key = new MergeKey(update.dimension(), update.minute(), update.key(), update.member());
            merged.merge(key, update, (existing, incoming) -> new FrequencyUpdate(
                    existing.dimension(),
                    existing.minute(),
                    existing.key(),
                    existing.member(),
                    existing.effectiveDelta() + incoming.effectiveDelta()
            ));
        }
        return new ArrayList<>(merged.values());
    }

    private FrequencyUpdate normalizeUpdate(FrequencyUpdate update) {
        String resolvedKey = (update.key() != null && !update.key().isBlank())
                ? update.key()
                : keyFor(update.minute(), update.dimension());
        return new FrequencyUpdate(
                update.dimension(),
                update.minute(),
                resolvedKey,
                update.member(),
                update.effectiveDelta()
        );
    }

    private int resolveTopLimit() {
        if (dynamicConfigService != null) {
            int dynamicLimit = dynamicConfigService.effectiveFrequencyGuard().topLimit();
            if (dynamicLimit > 0) {
                return dynamicLimit;
            }
        }
        return staticTopLimit > 0 ? staticTopLimit : FrequencyTimeWindow.DEFAULT_TOP_LIMIT;
    }

    private record MergeKey(FrequencyDimension dimension, String minute, String key, String member) {
    }
}
