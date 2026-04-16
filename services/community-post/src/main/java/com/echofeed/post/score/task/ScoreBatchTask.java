package com.echofeed.post.score.task;

import io.github.kuebyte.base.redis.DistributedLockHelper;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.score.service.ScoreBatchService;
import com.echofeed.post.score.util.ScoreTimeHelper;
import com.echofeed.post.score.vo.BatchRunVO;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 月度贡献积分榜每日 12:00（Asia/Shanghai）快照定时调度任务（薄调度入口）：
 * <ul>
 *     <li>每分钟轮询检查是否到达新的 12:00 截止点，持 Redisson Watchdog 分布式锁防止多副本重入；</li>
 *     <li>仅在批次实际发布成功（非 skipped）时推进本地水位，确保失败或他节点中断后可由存活副本自动接力恢复。</li>
 * </ul>
 */
@Slf4j
@Component
public class ScoreBatchTask {

    private static final String BATCH_LOCK_KEY_PREFIX = "community:score:batch:lock:";

    private final ScoreBatchService scoreBatchService;
    private final DistributedLockHelper distributedLockHelper;
    private final boolean enabled;
    private final AtomicReference<Instant> lastSucceededCutoff = new AtomicReference<>();

    public ScoreBatchTask(
            ScoreBatchService scoreBatchService,
            CommunityPostProperties properties,
            @Nullable DistributedLockHelper distributedLockHelper
    ) {
        this.scoreBatchService = scoreBatchService;
        this.distributedLockHelper = distributedLockHelper;
        this.enabled = properties != null
                && properties.getScore() != null
                && properties.getScore().isBatchEnabled();
    }

    /**
     * 每分钟定时轮询一次（启动延迟 60 秒避免干扰服务初始化与测试上下文启动）。
     */
    @Scheduled(
            fixedDelayString = "${echofeed.post.score.batch-poll-interval-ms:60000}",
            initialDelayString = "${echofeed.post.score.batch-initial-delay-ms:60000}"
    )
    public void scheduledTick() {
        tick();
    }

    /**
     * 单次截止点检查与批次触发（供定时任务与单元测试直接调用）。
     */
    public void tick() {
        if (!enabled || scoreBatchService == null || !scoreBatchService.isEnabled()) {
            return;
        }
        Instant cutoff = ScoreTimeHelper.latestCutoff(scoreBatchService.now());
        Instant prev = lastSucceededCutoff.get();
        if (prev != null && !cutoff.isAfter(prev)) {
            return;
        }

        // 多副本部署下通过 Redisson 分布式锁防并发重入，抢锁失败直接跳过且不推进本地水位
        RLock lock = null;
        if (distributedLockHelper != null) {
            try {
                lock = distributedLockHelper.getLock(buildBatchLockKey(cutoff));
                if (!lock.tryLock(0L, -1L, TimeUnit.SECONDS)) {
                    log.info("月度贡献积分快照批次正由其他实例执行，本次轮询跳过 cutoff={}",
                            ScoreTimeHelper.formatRfc3339(cutoff));
                    return;
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                log.warn("获取月度贡献积分快照分布式锁被中断 cutoff={}", ScoreTimeHelper.formatRfc3339(cutoff));
                return;
            } catch (Exception ex) {
                log.warn("获取月度贡献积分快照分布式锁异常 cutoff={}: {}",
                        ScoreTimeHelper.formatRfc3339(cutoff), ex.getMessage());
                return;
            }
        }

        try {
            BatchRunVO result = scoreBatchService.runBatch(cutoff);
            // 仅当本次批次实际完成发布（非 skipped）才推进本地水位，避免他节点异常中断后副本停止接力
            if (result != null && !result.isSkipped()) {
                lastSucceededCutoff.updateAndGet(existing ->
                        (existing == null || cutoff.isAfter(existing)) ? cutoff : existing
                );
            } else {
                log.debug("月度贡献积分快照批次本次跳过，暂不推进本地水位 cutoff={}",
                        ScoreTimeHelper.formatRfc3339(cutoff));
            }
        } catch (Exception ex) {
            // 失败时不更新水位，等待下一分钟自动重试（允许对同一 cutoff 覆盖失败批次）
            log.warn("月度贡献积分快照批次执行失败 cutoff={}: {}", ScoreTimeHelper.formatRfc3339(cutoff), ex.getMessage());
        } finally {
            if (distributedLockHelper != null && lock != null) {
                distributedLockHelper.unlockSafely(lock);
            }
        }
    }

    public static String buildBatchLockKey(Instant cutoff) {
        return BATCH_LOCK_KEY_PREFIX + cutoff.getEpochSecond();
    }
}
