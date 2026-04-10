package com.echofeed.post.service;

import com.echofeed.post.common.ScoreReconcileHook;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostPublishTaskEntity;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.enums.PublishTaskStatus;
import com.echofeed.post.manager.PostCacheManager;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.mapper.PostMapper;
import com.echofeed.post.mapper.PostPublishEventOutboxMapper;
import com.echofeed.post.mapper.PostPublishTaskMapper;
import com.echofeed.post.mq.PostChangeEvent;
import com.echofeed.post.mq.PostEventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 帖子定时发布后台执行服务：
 * <ul>
 *     <li>通过 PG {@code tbl_post_publish_tasks} 的 {@code FOR UPDATE SKIP LOCKED} 分布式租约抢锁与 {@code lease_owner} 围栏防脑裂；</li>
 *     <li>到点后在同一事务内将帖子转为已发布并写入 {@code tbl_post_publish_event_outbox}；</li>
 *     <li>Redis 详情缓存失效与积分对账回调统一置于 {@code afterCommit} 执行，失败终态回写包裹独立事务保证原子一致。</li>
 * </ul>
 */
@Slf4j
@Service
public class ScheduledPublishService {

    private static final int MAX_TASK_ATTEMPTS = 8;

    public record RunReport(int claimed, int succeeded, int retried, int failed, int stale) {
    }

    public enum TaskOutcome {
        SUCCEEDED,
        RETRIED,
        FAILED,
        STALE
    }

    private final PostPublishTaskMapper publishTaskMapper;
    private final PostPublishEventOutboxMapper publishOutboxMapper;
    private final PostMapper postMapper;
    private final PostEventPublisher eventPublisher;
    private final PostCacheManager postCacheManager;
    private final CommunityPostProperties properties;
    private final ObjectProvider<ScoreReconcileHook> scoreHookProvider;
    private final PostTransactionHelper txHelper;
    private final String leaseOwner;

    @Autowired
    public ScheduledPublishService(
            PostPublishTaskMapper publishTaskMapper,
            PostPublishEventOutboxMapper publishOutboxMapper,
            PostMapper postMapper,
            PostEventPublisher eventPublisher,
            PostCacheManager postCacheManager,
            CommunityPostProperties properties,
            ObjectProvider<ScoreReconcileHook> scoreHookProvider,
            PostTransactionHelper txHelper
    ) {
        this.publishTaskMapper = publishTaskMapper;
        this.publishOutboxMapper = publishOutboxMapper;
        this.postMapper = postMapper;
        this.eventPublisher = eventPublisher;
        this.postCacheManager = postCacheManager;
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.scoreHookProvider = scoreHookProvider;
        this.txHelper = txHelper != null ? txHelper : PostTransactionHelper.noOp();
        this.leaseOwner = buildLeaseOwner();
    }

    public String getLeaseOwner() {
        return leaseOwner;
    }

    /**
     * 执行单轮定时发布扫描（最多连续处理 {@code maxBatchesPerRun} 批）。
     */
    public RunReport runOnce() {
        CommunityPostProperties.ScheduledPublishConfig cfg = properties.getScheduledPublish();
        int batchSize = Math.max(cfg.getBatchSize(), 1);
        int maxBatches = Math.max(cfg.getMaxBatchesPerRun(), 1);
        long leaseSec = cfg.getLeaseDuration() != null && cfg.getLeaseDuration().toSeconds() > 0L
                ? cfg.getLeaseDuration().toSeconds()
                : 30L;

        int claimed = 0;
        int succeeded = 0;
        int retried = 0;
        int failed = 0;
        int stale = 0;

        for (int b = 0; b < maxBatches; b++) {
            long nowSec = Instant.now().getEpochSecond();
            List<PostPublishTaskEntity> tasks = publishTaskMapper.claimDueTasks(
                    nowSec, leaseOwner, nowSec + leaseSec, batchSize);
            if (tasks == null || tasks.isEmpty()) {
                break;
            }
            claimed += tasks.size();
            for (PostPublishTaskEntity task : tasks) {
                if (task == null || task.getId() == null) {
                    continue;
                }
                TaskOutcome outcome;
                try {
                    outcome = processClaimedTask(task, Instant.now().getEpochSecond());
                } catch (Exception ex) {
                    log.error("[scheduled-publish] 单条任务执行发生未捕获异常 taskId={} postId={}: {}",
                            task.getId(), task.getPostId(), ex.getMessage(), ex);
                    outcome = TaskOutcome.FAILED;
                }
                switch (outcome) {
                    case SUCCEEDED -> succeeded++;
                    case RETRIED -> retried++;
                    case FAILED -> failed++;
                    case STALE -> stale++;
                }
            }
            if (tasks.size() < batchSize) {
                break;
            }
        }
        if (claimed > 0) {
            log.info("[scheduled-publish] 本轮完成 claimed={} succeeded={} retried={} failed={} stale={}",
                    claimed, succeeded, retried, failed, stale);
        }
        return new RunReport(claimed, succeeded, retried, failed, stale);
    }

    /**
     * 处理单条已认领的定时发布任务（原子事务流转 + Outbox 写入 + afterCommit 副作用）。
     */
    public TaskOutcome processClaimedTask(PostPublishTaskEntity task, long nowSec) {
        try {
            TaskOutcome outcome = txHelper.execute(() -> executeTaskInTx(task, nowSec));
            return outcome != null ? outcome : TaskOutcome.FAILED;
        } catch (LeaseLostException ex) {
            log.warn("[scheduled-publish] 任务租约已失效，放弃提交 taskId={} postId={} leaseOwner={}",
                    task.getId(), task.getPostId(), leaseOwner);
            return TaskOutcome.STALE;
        } catch (Exception ex) {
            log.warn("[scheduled-publish] 执行任务异常 taskId={} postId={}: {}",
                    task.getId(), task.getPostId(), ex.getMessage());
            int attempt = task.getAttemptCount() != null ? task.getAttemptCount() : 1;
            String reason = truncate(ex.getMessage(), 240);
            try {
                if (attempt >= MAX_TASK_ATTEMPTS) {
                    txHelper.executeVoid(() -> {
                        int marked = publishTaskMapper.markTerminal(
                                task.getId(),
                                leaseOwner,
                                (short) PublishTaskStatus.FAILED.getCode(),
                                PostConstants.SCHEDULE_FAIL_EXECUTION,
                                reason,
                                nowSec
                        );
                        if (marked > 0) {
                            postMapper.markScheduledPostFailed(task.getPostId(), task.getId(), nowSec);
                            long pid = task.getPostId();
                            txHelper.afterCommit(() -> postCacheManager.evictPostDetail(pid));
                        }
                    });
                    return TaskOutcome.FAILED;
                }
                long backoffSec = Math.min(300L, 5L * (1L << Math.min(attempt, 6)));
                publishTaskMapper.markRetrying(
                        task.getId(),
                        leaseOwner,
                        nowSec + backoffSec,
                        PostConstants.SCHEDULE_FAIL_EXECUTION,
                        reason,
                        nowSec
                );
                return TaskOutcome.RETRIED;
            } catch (Exception markEx) {
                log.error("[scheduled-publish] 回写任务失败/重试状态异常 taskId={} postId={}: {}",
                        task.getId(), task.getPostId(), markEx.getMessage(), markEx);
                return attempt >= MAX_TASK_ATTEMPTS ? TaskOutcome.FAILED : TaskOutcome.RETRIED;
            }
        }
    }

    private TaskOutcome executeTaskInTx(PostPublishTaskEntity task, long nowSec) {
        PostEntity post = postMapper.lockById(task.getPostId());
        if (post == null
                || Boolean.TRUE.equals(post.getIsDeleted())
                || post.getStatus() == null
                || post.getStatus() != PostStatus.SCHEDULED_PENDING.getCode()
                || !Objects.equals(post.getCurrentPublishTaskId(), task.getId())) {
            publishTaskMapper.markTerminal(
                    task.getId(),
                    leaseOwner,
                    (short) PublishTaskStatus.STALE.getCode(),
                    PostConstants.SCHEDULE_FAIL_INVARIANT,
                    "帖子状态或当前任务指针已变更，任务作废",
                    nowSec
            );
            return TaskOutcome.STALE;
        }

        Duration overdueWindow = properties.getScheduledPublish().getOverdueWindow();
        long overdueSec = overdueWindow != null && overdueWindow.toSeconds() > 0L
                ? overdueWindow.toSeconds()
                : 86400L;
        long scheduledAt = task.getScheduledAt() != null ? task.getScheduledAt() : nowSec;
        if (nowSec - scheduledAt > overdueSec) {
            int marked = publishTaskMapper.markTerminal(
                    task.getId(),
                    leaseOwner,
                    (short) PublishTaskStatus.FAILED.getCode(),
                    PostConstants.SCHEDULE_FAIL_OVERDUE,
                    "定时发布任务已超过最大允许延迟窗口",
                    nowSec
            );
            if (marked > 0) {
                postMapper.markScheduledPostFailed(post.getId(), task.getId(), nowSec);
                long postId = post.getId();
                txHelper.afterCommit(() -> postCacheManager.evictPostDetail(postId));
            }
            return TaskOutcome.FAILED;
        }

        int updated = postMapper.markScheduledPostPublished(post.getId(), task.getId(), nowSec, nowSec);
        if (updated <= 0) {
            publishTaskMapper.markTerminal(
                    task.getId(),
                    leaseOwner,
                    (short) PublishTaskStatus.STALE.getCode(),
                    PostConstants.SCHEDULE_FAIL_INVARIANT,
                    "CAS 更新帖子为已发布态失败，任务作废",
                    nowSec
            );
            return TaskOutcome.STALE;
        }

        int taskUpdated = publishTaskMapper.markSucceeded(task.getId(), leaseOwner, nowSec);
        if (taskUpdated <= 0) {
            // 租约围栏校验未命中说明租约已被其他实例接管，抛异常回滚事务避免脑裂写入
            throw new LeaseLostException(task.getId());
        }
        post.setStatus((short) PostStatus.PUBLISHED.getCode());
        post.setPublishedAt(nowSec);
        post.setCurrentPublishTaskId(null);

        PostChangeEvent evt = eventPublisher.buildEvent(
                PostConstants.POST_EVENT_PUBLISH,
                post,
                null,
                task.getCreatedBy() != null ? task.getCreatedBy() : 0L,
                task.getRequestId() != null ? task.getRequestId() : "",
                task.getId(),
                task.getGeneration()
        );
        String eventKey = "scheduled-publish:" + post.getId() + ":" + task.getId() + ":" + task.getGeneration();
        evt.setEventId(eventKey);
        String payload = eventPublisher.serializeEvent(evt);
        publishOutboxMapper.insertIgnore(eventKey, post.getId(), eventPublisher.getTopic(), payload, nowSec);

        long postId = post.getId();
        txHelper.afterCommit(() -> {
            postCacheManager.evictPostDetail(postId);
            notifyScorePublished(post, nowSec);
        });
        return TaskOutcome.SUCCEEDED;
    }

    private void notifyScorePublished(PostEntity post, long publishedSec) {
        ScoreReconcileHook hook = scoreHookProvider != null ? scoreHookProvider.getIfAvailable() : null;
        if (hook == null) {
            return;
        }
        try {
            long userId = PostDomainRules.resolveOwnerUserId(post);
            long spaceId = post.getSourceSpaceId() != null ? post.getSourceSpaceId() : 0L;
            OffsetDateTime pubAt = Instant.ofEpochSecond(publishedSec).atZone(PostConstants.SHANGHAI_ZONE).toOffsetDateTime();
            hook.onPostPublished(post.getId(), userId, spaceId, pubAt);
        } catch (Exception ex) {
            log.warn("[scheduled-publish] 触发积分对账失败 postId={}: {}", post.getId(), ex.getMessage());
        }
    }

    private static String buildLeaseOwner() {
        String host = "localhost";
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {
        }
        return host + "-" + ProcessHandle.current().pid() + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return "";
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    /**
     * 租约围栏校验失败内部异常，用于触发数据库事务回滚并中止脑裂提交。
     */
    private static final class LeaseLostException extends RuntimeException {
        LeaseLostException(long taskId) {
            super("scheduled publish task lease lost: " + taskId);
        }
    }
}
