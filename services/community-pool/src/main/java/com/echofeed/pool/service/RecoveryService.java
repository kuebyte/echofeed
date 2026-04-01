package com.echofeed.pool.service;

import com.echofeed.api.pool.dto.RecoveryResultDTO;
import com.echofeed.api.pool.dto.RecoveryRunRequestDTO;
import com.echofeed.api.pool.dto.RecoveryStatusResponseDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.config.PoolAsyncConfiguration;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.entity.PostStatisticsEntity;
import com.echofeed.pool.entity.TagEntity;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.manager.InvertedIndexCacheManager.RecoveryWriteEntry;
import com.echofeed.pool.manager.PostHashMapper;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.mapper.PostMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * PG -> Redis 在架帖子正排 Hash 与倒排 ZSET 异步数据恢复服务（仅在 {@code all} / {@code api} Profile 下装配）。
 * <p>
 * <ul>
 *     <li>基于 Redisson 分布式锁（{@link PoolRedisKeys#RECOVERY_LOCK_KEY}，Watchdog 自动续期 + {@code isHeldByCurrentThread} 安全释放）
 *     防止多副本并发全量恢复引发写风暴；</li>
 *     <li>通过 Spring 托管虚拟线程执行器（{@link PoolAsyncConfiguration#POOL_VIRTUAL_TASK_EXECUTOR}）调度异步执行，
 *     并使用 {@code id > afterId} 游标分页扫描替代深分页 {@code OFFSET}。</li>
 * </ul>
 */
@Slf4j
@Service
@ConditionalOnPoolRole(PoolRole.API)
public class RecoveryService {

    public static final String SCENE_DISCOVER = "discover";
    public static final String SCENE_FEATURED = "featured";
    public static final String SCENE_BOTH = "both";
    private static final int DEFAULT_BATCH_SIZE = 200;
    private static final int DRY_RUN_SAMPLE_SIZE = 30;
    private static final long LOCK_ACQUIRE_WAIT_SECONDS = 5L;

    private final InvertedIndexCacheManager invertedIndexCacheManager;
    private final PostMapper postMapper;
    private final PostMetadataLoader postMetadataLoader;
    private final PostHashMapper postHashMapper;
    private final RedissonClient redissonClient;
    private final AsyncTaskExecutor taskExecutor;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Object stateLock = new Object();
    private Long startedAtUnix;
    private Long lastFinishedAtUnix;
    private RecoveryResultDTO lastResult;

    @Autowired
    public RecoveryService(
            InvertedIndexCacheManager invertedIndexCacheManager,
            PostMapper postMapper,
            PostMetadataLoader postMetadataLoader,
            PostHashMapper postHashMapper,
            ObjectProvider<RedissonClient> redissonClientProvider,
            @Qualifier(PoolAsyncConfiguration.POOL_VIRTUAL_TASK_EXECUTOR)
            ObjectProvider<AsyncTaskExecutor> taskExecutorProvider
    ) {
        this(
                invertedIndexCacheManager,
                postMapper,
                postMetadataLoader,
                postHashMapper,
                redissonClientProvider != null ? redissonClientProvider.getIfAvailable() : null,
                taskExecutorProvider != null ? taskExecutorProvider.getIfAvailable() : null
        );
    }

    public RecoveryService(
            InvertedIndexCacheManager invertedIndexCacheManager,
            PostMapper postMapper,
            PostMetadataLoader postMetadataLoader,
            PostHashMapper postHashMapper,
            RedissonClient redissonClient,
            AsyncTaskExecutor taskExecutor
    ) {
        this.invertedIndexCacheManager = invertedIndexCacheManager;
        this.postMapper = postMapper;
        this.postMetadataLoader = postMetadataLoader;
        this.postHashMapper = postHashMapper;
        this.redissonClient = redissonClient;
        this.taskExecutor = taskExecutor != null ? taskExecutor : defaultVirtualTaskExecutor();
    }

    /**
     * 获取当前恢复任务状态快照（结合本机状态与集群分布式锁状态）。
     */
    public RecoveryStatusResponseDTO status() {
        boolean distributedLocked = false;
        if (!running.get() && redissonClient != null) {
            try {
                RLock lock = redissonClient.getLock(PoolRedisKeys.RECOVERY_LOCK_KEY);
                distributedLocked = lock != null && lock.isLocked();
            } catch (RuntimeException ex) {
                log.warn("[pool-recovery] 查询分布式恢复锁状态失败: lockKey={}, err={}",
                        PoolRedisKeys.RECOVERY_LOCK_KEY, ex.getMessage());
            }
        }
        synchronized (stateLock) {
            return RecoveryStatusResponseDTO.builder()
                    .running(running.get() || distributedLocked)
                    .startedAt(startedAtUnix)
                    .lastFinishedAt(lastFinishedAtUnix)
                    .lastResult(lastResult)
                    .build();
        }
    }

    /**
     * 异步启动恢复任务；若本机或集群其他副本已有任务正在执行，则抛出 409 {@link BusinessException}。
     */
    public void runAsync(RecoveryRunRequestDTO req) {
        if (!running.compareAndSet(false, true)) {
            throw BusinessException.conflict("recovery already running");
        }

        final int batchSize = req.getBatchSize() > 0 ? req.getBatchSize() : DEFAULT_BATCH_SIZE;
        final String scene = (req.getScene() == null || req.getScene().isBlank()) ? SCENE_BOTH : req.getScene().trim();
        final boolean dryRun = req.isDryRun();
        final boolean forwardOnly = req.isForwardOnly();
        final boolean invertedOnly = req.isInvertedOnly();

        // 在实际执行恢复的工作线程中抢锁与释放，保证 Redisson RLock 的 Watchdog 续期与 isHeldByCurrentThread 释放归属同一线程
        CompletableFuture<Boolean> lockReadyFuture = new CompletableFuture<>();
        AtomicBoolean callerAborted = new AtomicBoolean(false);

        try {
            taskExecutor.execute(() -> {
                RLock lock = null;
                boolean ownsRunningFlag = true;
                try {
                    try {
                        lock = tryAcquireDistributedLock();
                    } catch (Throwable ex) {
                        running.set(false);
                        ownsRunningFlag = false;
                        lockReadyFuture.completeExceptionally(ex);
                        return;
                    }

                    if (callerAborted.get()) {
                        return;
                    }

                    synchronized (stateLock) {
                        startedAtUnix = Instant.now().getEpochSecond();
                    }
                    lockReadyFuture.complete(true);

                    RecoveryResultDTO res = doExecuteRecovery(scene, batchSize, dryRun, forwardOnly, invertedOnly);
                    synchronized (stateLock) {
                        lastFinishedAtUnix = Instant.now().getEpochSecond();
                        lastResult = res;
                    }
                } catch (Throwable ex) {
                    log.error("[pool-recovery] 异步恢复任务执行异常: scene={}, err={}", scene, ex.getMessage(), ex);
                } finally {
                    if (ownsRunningFlag) {
                        running.set(false);
                    }
                    unlockSafely(lock);
                }
            });
        } catch (Throwable ex) {
            running.set(false);
            throw ex;
        }

        try {
            lockReadyFuture.get(LOCK_ACQUIRE_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException runtimeEx) {
                throw runtimeEx;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw BusinessException.internalError("recovery start failed", cause);
        } catch (InterruptedException ex) {
            callerAborted.set(true);
            Thread.currentThread().interrupt();
            throw BusinessException.internalError("recovery lock interrupted", ex);
        } catch (TimeoutException ex) {
            callerAborted.set(true);
            throw BusinessException.internalError("recovery lock acquire timeout", ex);
        }
    }

    /**
     * 同步执行恢复逻辑（受 Redisson 分布式锁保护，也供单元测试直接验证）。
     */
    public RecoveryResultDTO executeRecovery(
            String scene,
            int batchSize,
            boolean dryRun,
            boolean forwardOnly,
            boolean invertedOnly
    ) {
        RLock lock = tryAcquireDistributedLock();
        try {
            return doExecuteRecovery(scene, batchSize, dryRun, forwardOnly, invertedOnly);
        } finally {
            unlockSafely(lock);
        }
    }

    private RLock tryAcquireDistributedLock() {
        if (redissonClient == null) {
            log.warn("[pool-recovery] RedissonClient 未装配，降级仅使用本机防重锁执行恢复任务");
            return null;
        }
        RLock lock = redissonClient.getLock(PoolRedisKeys.RECOVERY_LOCK_KEY);
        boolean locked;
        try {
            locked = lock.tryLock(0L, -1L, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw BusinessException.internalError("recovery lock interrupted", ex);
        }
        if (!locked) {
            log.warn("[pool-recovery] 分布式恢复锁已被其他副本持有，拒绝并发执行: lockKey={}", PoolRedisKeys.RECOVERY_LOCK_KEY);
            throw BusinessException.conflict("recovery already running");
        }
        return lock;
    }

    private void unlockSafely(RLock lock) {
        if (lock == null) {
            return;
        }
        try {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        } catch (RuntimeException ex) {
            log.warn("[pool-recovery] 释放分布式恢复锁异常: lockKey={}, err={}",
                    PoolRedisKeys.RECOVERY_LOCK_KEY, ex.getMessage());
        }
    }

    private RecoveryResultDTO doExecuteRecovery(
            String scene,
            int batchSize,
            boolean dryRun,
            boolean forwardOnly,
            boolean invertedOnly
    ) {
        long startMs = System.currentTimeMillis();
        RecoveryResultDTO result = new RecoveryResultDTO();
        result.setDryRun(dryRun);
        List<String> allSampleCommands = dryRun ? new ArrayList<>() : null;

        List<String> scenes = SCENE_BOTH.equals(scene)
                ? List.of(SCENE_DISCOVER, SCENE_FEATURED)
                : List.of(scene);

        int perSceneSample = Math.max(2, DRY_RUN_SAMPLE_SIZE / scenes.size());
        log.info("[pool-recovery] 开始执行恢复任务: scene={}, batchSize={}, dryRun={}, forwardOnly={}, invertedOnly={}",
                scene, batchSize, dryRun, forwardOnly, invertedOnly);

        for (String sc : scenes) {
            SceneRecoverySummary summary = recoverScene(sc, batchSize, dryRun, forwardOnly, invertedOnly, perSceneSample);
            result.setForwardWritten(result.getForwardWritten() + summary.forwardWritten());
            result.setInvertedWritten(result.getInvertedWritten() + summary.invertedWritten());
            result.setTotalProcessed(result.getTotalProcessed() + summary.forwardWritten() + summary.invertedWritten());
            if (allSampleCommands != null && summary.sampleCommands() != null) {
                allSampleCommands.addAll(summary.sampleCommands());
            }
            if (summary.error() != null && !summary.error().isEmpty() && result.getError().isEmpty()) {
                result.setError(summary.error());
            }
        }

        if (dryRun) {
            result.setCommands(allSampleCommands != null ? allSampleCommands : Collections.emptyList());
        }
        result.setDurationMs(System.currentTimeMillis() - startMs);
        log.info("[pool-recovery] 恢复任务结束: total={}, forward={}, inverted={}, durationMs={}, dryRun={}, error={}",
                result.getTotalProcessed(), result.getForwardWritten(), result.getInvertedWritten(),
                result.getDurationMs(), result.isDryRun(), result.getError());
        return result;
    }

    private SceneRecoverySummary recoverScene(
            String scene,
            int batchSize,
            boolean dryRun,
            boolean forwardOnly,
            boolean invertedOnly,
            int maxSampleCmds
    ) {
        int targetAudience = SCENE_FEATURED.equals(scene)
                ? PoolConstants.TARGET_AUDIENCE_FEATURED
                : PoolConstants.TARGET_AUDIENCE_DISCOVER;
        String indexName = SCENE_FEATURED.equals(scene)
                ? PoolRedisKeys.FEATURED_INVERTED_INDEX
                : PoolRedisKeys.DISCOVER_INVERTED_INDEX;

        int fwdCount = 0;
        int invCount = 0;
        List<String> sampleCmds = new ArrayList<>();
        String error = null;
        long nowUnix = Instant.now().getEpochSecond();
        Map<Long, PostScenePinEntity> activePins = postMetadataLoader.loadActivePinsMap(scene, nowUnix);

        long afterId = 0L;
        while (true) {
            List<PostEntity> posts;
            try {
                posts = postMapper != null
                        ? postMapper.listForRecoveryAfterId(targetAudience, afterId, batchSize)
                        : Collections.emptyList();
            } catch (Exception ex) {
                error = "list posts scene=" + scene + " afterId=" + afterId + ": " + ex.getMessage();
                break;
            }
            if (posts == null || posts.isEmpty()) {
                break;
            }

            Map<Long, List<TagEntity>> tagMap = Collections.emptyMap();
            Map<Long, PostStatisticsEntity> statMap = Collections.emptyMap();
            if (SCENE_DISCOVER.equals(scene) && !invertedOnly) {
                List<Long> postIds = posts.stream().map(PostEntity::getId).toList();
                try {
                    tagMap = postMetadataLoader.loadTagsByPostIds(postIds);
                    statMap = postMetadataLoader.loadStatsByPostIds(postIds);
                } catch (Exception ex) {
                    error = "load tags/stats scene=" + scene + " afterId=" + afterId + ": " + ex.getMessage();
                    break;
                }
            }

            if (dryRun) {
                for (PostEntity p : posts) {
                    if (!invertedOnly) {
                        fwdCount++;
                    }
                    if (!forwardOnly) {
                        invCount++;
                    }
                    List<String> cmds = buildSampleCommands(
                            scene, indexName, p, tagMap.get(p.getId()), statMap.get(p.getId()),
                            activePins.get(p.getId()), nowUnix, forwardOnly, invertedOnly);
                    if (sampleCmds.size() < maxSampleCmds) {
                        int need = maxSampleCmds - sampleCmds.size();
                        sampleCmds.addAll(cmds.subList(0, Math.min(cmds.size(), need)));
                    }
                }
                ensureBothCommandTypes(sampleCmds, indexName, forwardOnly, invertedOnly);
            } else {
                List<RecoveryWriteEntry> batchEntries = new ArrayList<>(posts.size());
                for (PostEntity p : posts) {
                    Map<String, String> fwdFields = null;
                    if (!invertedOnly) {
                        fwdFields = buildForwardFieldsForScene(
                                scene, p, tagMap.get(p.getId()), statMap.get(p.getId()), activePins.get(p.getId()), nowUnix);
                        fwdCount++;
                    }
                    String invKey = null;
                    String member = null;
                    double score = (double) p.effectivePublishTimeUnix();
                    if (!forwardOnly) {
                        invKey = indexName;
                        member = Long.toString(p.getId());
                        invCount++;
                    }
                    batchEntries.add(new RecoveryWriteEntry(
                            PoolRedisKeys.postHashKey(p.getId()), fwdFields, invKey, member, score));
                }
                try {
                    invertedIndexCacheManager.writeRecoveryBatch(batchEntries);
                } catch (Exception ex) {
                    if (error == null) {
                        error = "pipeline exec scene=" + scene + ": " + ex.getMessage();
                    }
                }
            }

            long nextAfterId = afterId;
            for (PostEntity p : posts) {
                if (p != null && p.getId() != null && p.getId() > nextAfterId) {
                    nextAfterId = p.getId();
                }
            }
            if (nextAfterId <= afterId || posts.size() < batchSize) {
                break;
            }
            afterId = nextAfterId;
        }
        return new SceneRecoverySummary(fwdCount, invCount, sampleCmds, error);
    }

    private Map<String, String> buildForwardFieldsForScene(
            String scene,
            PostEntity p,
            List<TagEntity> tags,
            PostStatisticsEntity stats,
            PostScenePinEntity pin,
            long nowUnix
    ) {
        if (SCENE_FEATURED.equals(scene)) {
            return postHashMapper.buildFeaturedHashFields(p, nowUnix);
        }
        return postHashMapper.buildDiscoverHashFields(p, tags, stats, pin, nowUnix);
    }

    private List<String> buildSampleCommands(
            String scene,
            String indexName,
            PostEntity p,
            List<TagEntity> tags,
            PostStatisticsEntity stats,
            PostScenePinEntity pin,
            long nowUnix,
            boolean forwardOnly,
            boolean invertedOnly
    ) {
        List<String> cmds = new ArrayList<>(2);
        if (!invertedOnly) {
            Map<String, String> fields = buildForwardFieldsForScene(scene, p, tags, stats, pin, nowUnix);
            StringBuilder sb = new StringBuilder("HSET ").append(PoolRedisKeys.postHashKey(p.getId()));
            for (Map.Entry<String, String> e : fields.entrySet()) {
                sb.append(' ').append(e.getKey()).append(' ').append(e.getValue());
            }
            cmds.add(sb.toString());
        }
        if (!forwardOnly) {
            cmds.add("ZADD " + indexName + " " + p.effectivePublishTimeUnix() + " " + p.getId());
        }
        return cmds;
    }

    private void ensureBothCommandTypes(List<String> cmds, String indexName, boolean forwardOnly, boolean invertedOnly) {
        if (cmds.isEmpty()) {
            return;
        }
        boolean hasForward = cmds.stream().anyMatch(c -> c.startsWith("HSET "));
        boolean hasInverted = cmds.stream().anyMatch(c -> c.startsWith("ZADD "));
        if (!invertedOnly && !hasForward) {
            cmds.add("HSET " + PoolRedisKeys.postHashKey(0L) + " <fields...>  # (no posts sampled)");
        }
        if (!forwardOnly && !hasInverted) {
            cmds.add("ZADD " + indexName + " <score> <post_id>  # (no posts sampled)");
        }
    }

    private static AsyncTaskExecutor defaultVirtualTaskExecutor() {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("pool-vt-");
        executor.setVirtualThreads(true);
        return executor;
    }

    private record SceneRecoverySummary(
            int forwardWritten,
            int invertedWritten,
            List<String> sampleCommands,
            String error
    ) {
    }
}
