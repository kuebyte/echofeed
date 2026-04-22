package com.echofeed.post.comment.service;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.dto.CommentSettingsSnapshot;
import com.echofeed.post.comment.dto.CreateCommentReqDTO;
import com.echofeed.post.comment.dto.DeleteCommentReqDTO;
import com.echofeed.post.comment.dto.LikeCommentReqDTO;
import com.echofeed.post.comment.entity.CommentAuditRecordEntity;
import com.echofeed.post.comment.entity.CommentEntity;
import com.echofeed.post.comment.entity.CommentExtEntity;
import com.echofeed.post.comment.entity.CommentPostStateEntity;
import com.echofeed.post.comment.entity.CommentSceneSettingEntity;
import com.echofeed.post.comment.entity.InteractionReminderEntity;
import com.echofeed.post.comment.entity.projection.CommentDeleteCountsProjection;
import com.echofeed.post.comment.entity.projection.CommentPostCheckProjection;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.enums.CommentScene;
import com.echofeed.post.comment.enums.CommentStatus;
import com.echofeed.post.comment.manager.CommentAuditManager;
import com.echofeed.post.comment.manager.CommentAuditResult;
import com.echofeed.post.comment.manager.CommentIdentityManager;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.echofeed.post.comment.manager.CommentTrafficManager;
import com.echofeed.post.comment.manager.CommentTransactionManager;
import com.echofeed.post.comment.manager.FeaturedAnonymousIdentityManager;
import com.echofeed.post.comment.mapper.CommentAuditRecordMapper;
import com.echofeed.post.comment.mapper.CommentExtMapper;
import com.echofeed.post.comment.mapper.CommentLikeMapper;
import com.echofeed.post.comment.mapper.CommentMapper;
import com.echofeed.post.comment.mapper.CommentOpportunityMapper;
import com.echofeed.post.comment.mapper.CommentPostStateMapper;
import com.echofeed.post.comment.mapper.CommentSceneSettingMapper;
import com.echofeed.post.comment.mapper.InteractionReminderMapper;
import com.echofeed.post.comment.util.CommentAuthorPresenter;
import com.echofeed.post.comment.util.CommentContentRules;
import com.echofeed.post.comment.vo.CommentCreatedVO;
import com.echofeed.post.comment.vo.CommentDeletedVO;
import com.echofeed.post.comment.vo.CommentLikedVO;
import com.echofeed.post.comment.vo.CommentOpportunityVO;
import com.echofeed.post.comment.vo.CommentViewVO;
import com.echofeed.post.comment.vo.DiscoverCommentCreatedVO;
import com.echofeed.post.comment.vo.FeaturedCommentCreatedVO;
import com.echofeed.post.common.ScoreReconcileHook;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 评论写链路服务：负责发评（含限流、精选机会锁、幂等重放、同步审核与严格加锁顺序落库）、点赞/取消点赞与本人删评。
 * <p>
 * 事务边界红线：Redis 限流、机会锁、用户资料 RPC 及外部审核 HTTP 严格在数据库事务外执行；
 * 落库事务严格遵循 {@code scene_settings(FOR SHARE) -> posts(FOR SHARE) -> post_states(FOR UPDATE) -> nextval()} 锁序与单调不变式。
 */
@Slf4j
@Service
public class CommentCommandService {

    private final CommentMapper commentMapper;
    private final CommentExtMapper commentExtMapper;
    private final CommentLikeMapper commentLikeMapper;
    private final CommentPostStateMapper postStateMapper;
    private final CommentOpportunityMapper opportunityMapper;
    private final CommentAuditRecordMapper auditRecordMapper;
    private final InteractionReminderMapper reminderMapper;
    private final CommentSceneSettingMapper sceneSettingMapper;
    private final CommentAuditManager auditManager;
    private final CommentTrafficManager trafficManager;
    private final CommentIdentityManager identityManager;
    private final FeaturedAnonymousIdentityManager anonymousIdentityManager;
    private final CommentSettingsManager settingsManager;
    private final CommentTransactionManager txManager;
    private final ScoreReconcileHook scoreReconcileHook;

    @Autowired
    public CommentCommandService(
            CommentMapper commentMapper,
            CommentExtMapper commentExtMapper,
            CommentLikeMapper commentLikeMapper,
            CommentPostStateMapper postStateMapper,
            CommentOpportunityMapper opportunityMapper,
            CommentAuditRecordMapper auditRecordMapper,
            InteractionReminderMapper reminderMapper,
            CommentSceneSettingMapper sceneSettingMapper,
            CommentAuditManager auditManager,
            CommentTrafficManager trafficManager,
            CommentIdentityManager identityManager,
            FeaturedAnonymousIdentityManager anonymousIdentityManager,
            CommentSettingsManager settingsManager,
            CommentTransactionManager txManager,
            ObjectProvider<ScoreReconcileHook> scoreReconcileHookProvider
    ) {
        this(
                commentMapper,
                commentExtMapper,
                commentLikeMapper,
                postStateMapper,
                opportunityMapper,
                auditRecordMapper,
                reminderMapper,
                sceneSettingMapper,
                auditManager,
                trafficManager,
                identityManager,
                anonymousIdentityManager,
                settingsManager,
                txManager,
                scoreReconcileHookProvider != null ? scoreReconcileHookProvider.getIfAvailable() : null
        );
    }

    /**
     * 供单元测试直接构造。
     */
    public CommentCommandService(
            CommentMapper commentMapper,
            CommentExtMapper commentExtMapper,
            CommentLikeMapper commentLikeMapper,
            CommentPostStateMapper postStateMapper,
            CommentOpportunityMapper opportunityMapper,
            CommentAuditRecordMapper auditRecordMapper,
            InteractionReminderMapper reminderMapper,
            CommentSceneSettingMapper sceneSettingMapper,
            CommentAuditManager auditManager,
            CommentTrafficManager trafficManager,
            CommentIdentityManager identityManager,
            FeaturedAnonymousIdentityManager anonymousIdentityManager,
            CommentSettingsManager settingsManager,
            CommentTransactionManager txManager,
            ScoreReconcileHook scoreReconcileHook
    ) {
        this.commentMapper = commentMapper;
        this.commentExtMapper = commentExtMapper;
        this.commentLikeMapper = commentLikeMapper;
        this.postStateMapper = postStateMapper;
        this.opportunityMapper = opportunityMapper;
        this.auditRecordMapper = auditRecordMapper;
        this.reminderMapper = reminderMapper;
        this.sceneSettingMapper = sceneSettingMapper;
        this.auditManager = auditManager;
        this.trafficManager = trafficManager;
        this.identityManager = identityManager;
        this.anonymousIdentityManager = anonymousIdentityManager;
        this.settingsManager = settingsManager;
        this.txManager = txManager != null ? txManager : CommentTransactionManager.noOp();
        this.scoreReconcileHook = scoreReconcileHook;
    }

    /**
     * 发布评论或回复（主发现流支持幂等重放，精选频道支持一次性机会锁与审核拒审消费机会）。
     */
    public CommentCreatedVO createComment(
            CommentActor actor,
            String scene,
            CreateCommentReqDTO req,
            Instant requestDeadline
    ) {
        NormalizedCreate input = normalizeCreateInput(actor, scene, req);
        boolean featured = CommentScene.isFeatured(scene);
        CommentOperationType op = CommentOperationType.forCreate(scene);

        // 1. 事务外执行固定窗口限流
        trafficManager.checkRateLimit(scene, actor.getId(), op, settingsManager.createRateLimitPerMinute());

        if (featured) {
            try (CommentTrafficManager.OpportunityLockHandle ignored = trafficManager.acquireOpportunityLock(
                    input.postId(), actor.getId(), settingsManager.opportunityLockTtlMs())) {
                return executeCreateFlow(actor, scene, input, requestDeadline);
            }
        }
        return executeCreateFlow(actor, scene, input, requestDeadline);
    }

    /**
     * 主发现流发评幂等预检（同 clientRequestId 同摘要直接重放，摘要不一致抛 409 idempotency_conflict）。
     */
    public CommentCreatedVO replayIfPresent(CommentActor actor, String scene, CreateCommentReqDTO req) {
        NormalizedCreate input = normalizeCreateInput(actor, scene, req);
        return replayNormalized(actor, scene, input);
    }

    /**
     * 执行发评事务落库与提交后积分钩子回调（供编排链路与单元测试直接验证落库行为）。
     */
    public CommentCreatedVO publishComment(
            CommentActor resolvedActor,
            String scene,
            CreateCommentReqDTO req,
            List<CommentAuditResult> auditResults
    ) {
        NormalizedCreate input = normalizeCreateInput(resolvedActor, scene, req);
        return publishNormalized(resolvedActor, scene, input, auditResults != null ? auditResults : List.of());
    }

    /**
     * 点赞或取消点赞评论（已消除精选场景无意义的用户资料 RPC 浪费）。
     */
    public CommentLikedVO likeComment(CommentActor actor, String scene, LikeCommentReqDTO req) {
        if (req == null || req.getCommentId() == null || req.getCommentId() <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String action = req.getAction() != null ? req.getAction().trim() : "";
        boolean wantLike;
        if ("like".equals(action)) {
            wantLike = true;
        } else if ("unlike".equals(action)) {
            wantLike = false;
        } else {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }

        int audience = CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        if (settingsManager.settingsFor(scene).sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        boolean featured = CommentScene.isFeatured(scene);
        long commentId = req.getCommentId();

        // 1. 事务外限流
        trafficManager.checkRateLimit(scene, actor.getId(), CommentOperationType.LIKE, settingsManager.likeRateLimitPerMinute());

        // 2. 仅在主发现流点赞且确实需要生成站内互动提醒时补全点赞者昵称（精选场景不发站内提醒，避免白白触发 2 次 RPC）
        CommentActor effectiveActor = actor;
        if (!featured && wantLike) {
            boolean needProfile = txManager.executeRead(() ->
                    commentMapper.needsLikeProfile(scene, commentId, actor.getId()));
            if (needProfile) {
                effectiveActor = identityManager.resolveProfile(actor);
            }
        }

        CommentActor txActor = effectiveActor;
        Instant now = Instant.now();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        return txManager.executeWrite(() -> {
            CommentEntity preTarget = commentMapper.selectForLike(scene, commentId, txActor.getId(), featured);
            if (preTarget == null) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }
            if (featured && (preTarget.getStatus() == null || preTarget.getStatus() != CommentConstants.STATUS_PUBLISHED)) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }

            // 按冻结锁序：先共享锁帖子，再排他锁评论
            CommentPostCheckProjection post = postStateMapper.lockPostForShare(preTarget.getPostId(), audience, featured);
            if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }

            CommentEntity target = commentMapper.lockBySceneAndIdForUpdate(scene, commentId);
            if (target == null
                    || target.getDeleted() == null || target.getDeleted() != 0
                    || target.getStatus() == null || target.getStatus() != CommentConstants.STATUS_PUBLISHED) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }

            Integer existingDeleted = commentLikeMapper.selectDeletedFlag(scene, commentId, txActor.getId());
            long delta = 0L;
            if (wantLike) {
                if (existingDeleted == null || existingDeleted != 0) {
                    commentLikeMapper.upsertLike(scene, commentId, txActor.getId(), nowUtc, nowUtc, 0);
                    delta = 1L;
                }
            } else {
                if (existingDeleted != null && existingDeleted == 0) {
                    commentLikeMapper.upsertLike(scene, commentId, txActor.getId(), nowUtc, nowUtc, 1);
                    delta = -1L;
                }
            }

            if (delta != 0L) {
                int updated = commentExtMapper.updateLikeCountDelta(scene, commentId, delta, nowUtc);
                if (updated != 1) {
                    throw CommentErrorCode.INTERNAL_ERROR.toException();
                }
                if (!featured && wantLike && target.getAuthorId() != null && target.getAuthorId() != txActor.getId()) {
                    InteractionReminderEntity reminder = new InteractionReminderEntity();
                    reminder.setScene(scene);
                    reminder.setType(CommentConstants.REMINDER_TYPE_LIKE);
                    reminder.setRecipientId(target.getAuthorId());
                    reminder.setActorId(txActor.getId());
                    reminder.setPostId(target.getPostId());
                    reminder.setSourceCommentId(target.getId());
                    reminder.setParentCommentId(target.getParentId() != null ? target.getParentId() : 0L);
                    reminder.setRootCommentId(target.getRootId() != null ? target.getRootId() : target.getId());
                    reminder.setActorName(txActor.getName() != null ? txActor.getName() : "");
                    reminder.setActorAnonymous(Boolean.FALSE);
                    reminder.setActorAnonymousNo(null);
                    reminder.setCreatedAt(nowUtc);
                    reminder.setUpdatedAt(nowUtc);
                    reminder.setDeleted(0);
                    reminderMapper.insertIgnoreConflict(reminder);
                }
            }

            Long currentLikes = commentExtMapper.selectLikeCount(scene, commentId);
            return new CommentLikedVO(scene, commentId, wantLike, currentLikes != null ? currentLikes : 0L, delta != 0L);
        });
    }

    /**
     * 删除本人评论（主发现流执行递归 CTE 级联软删子树并校验计数不变式；精选频道软删并扣减已公开统计）。
     */
    public CommentDeletedVO deleteComment(CommentActor actor, String scene, DeleteCommentReqDTO req) {
        if (req == null || req.getCommentId() == null || req.getCommentId() <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        int audience = CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        if (settingsManager.settingsFor(scene).sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        boolean featured = CommentScene.isFeatured(scene);
        long commentId = req.getCommentId();
        Instant now = Instant.now();
        long nowSec = now.getEpochSecond();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        DeleteTxResult result = txManager.executeWrite(() -> {
            CommentEntity pre = commentMapper.selectBySceneAndId(scene, commentId);
            if (pre == null) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }
            if (pre.getAuthorId() == null || pre.getAuthorId() != actor.getId()) {
                throw CommentErrorCode.PERMISSION_DENIED.toException();
            }

            CommentPostCheckProjection post = postStateMapper.lockPostForShare(pre.getPostId(), audience, featured);
            if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }
            postStateMapper.insertIgnoreConflict(scene, pre.getPostId(), nowUtc, nowUtc);
            postStateMapper.lockStateForUpdate(scene, pre.getPostId());

            CommentEntity target = commentMapper.lockBySceneAndIdForUpdate(scene, commentId);
            if (target == null) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }
            if (target.getAuthorId() == null || target.getAuthorId() != actor.getId()) {
                throw CommentErrorCode.PERMISSION_DENIED.toException();
            }
            if (target.getDeleted() != null && target.getDeleted() != 0) {
                return new DeleteTxResult(0L, false);
            }
            if (featured) {
                int status = target.getStatus() != null ? target.getStatus() : 0;
                if (status == CommentConstants.STATUS_RISK_DELETED) {
                    throw CommentErrorCode.PERMISSION_DENIED.toException();
                }
                int updated = commentMapper.softDeleteFeatured(scene, commentId, actor.getId(), nowSec, nowUtc);
                if (updated == 0) {
                    return new DeleteTxResult(0L, false);
                }
                commentExtMapper.softDeleteByCommentId(scene, commentId, nowUtc);
                commentLikeMapper.softDeleteByCommentId(scene, commentId, nowUtc);
                boolean wasPublished = status == CommentConstants.STATUS_PUBLISHED;
                if (wasPublished) {
                    int adj = postStateMapper.adjustFeaturedCounts(scene, target.getPostId(), -1, nowUtc);
                    if (adj != 1) {
                        throw CommentErrorCode.INTERNAL_ERROR.toException();
                    }
                }
                return new DeleteTxResult(wasPublished ? 1L : 0L, wasPublished);
            }

            if (target.getStatus() == null || target.getStatus() != CommentConstants.STATUS_PUBLISHED) {
                return new DeleteTxResult(0L, false);
            }
            CommentDeleteCountsProjection counts = commentMapper.cascadeDeleteDiscoverSubtree(
                    scene, target.getPostId(), commentId, nowSec, actor.getId(), nowUtc);
            if (counts == null
                    || counts.getRemoved() <= 0L
                    || counts.getRemoved() != counts.getExtRemoved()
                    || counts.getParentsExpected() != counts.getParentsUpdated()
                    || counts.getStatesUpdated() != 1L) {
                throw CommentErrorCode.INTERNAL_ERROR.toException();
            }
            return new DeleteTxResult(counts.getRemoved(), true);
        });

        if (result.shouldNotifyScore()) {
            notifyScoreRemovedSafely(commentId, OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
        }
        return new CommentDeletedVO(scene, commentId, result.removedPublicCount());
    }

    // ==================== 发评编排与事务落库内部方法 ====================

    private CommentCreatedVO executeCreateFlow(
            CommentActor actor,
            String scene,
            NormalizedCreate input,
            Instant requestDeadline
    ) {
        boolean featured = CommentScene.isFeatured(scene);

        // 1. 主发现流优先检查幂等重放（命中时跳过用户资料 RPC 与审核）
        if (!featured) {
            CommentCreatedVO replayed = replayNormalized(actor, scene, input);
            if (replayed != null) {
                return replayed;
            }
        } else {
            // 精选频道发评前预检机会是否已消耗与帖子是否开放评论
            precheckFeaturedOpportunity(scene, input);
        }

        // 2. 事务外补全实名资料快照
        CommentActor resolvedActor = identityManager.resolveProfile(actor);

        // 3. 事务外执行同步内容审核
        CommentAuditManager.AuditOutcome auditOutcome = auditManager.check(
                input.content(),
                settingsManager.auditTotalTimeout(),
                settingsManager.finalizeReserve(),
                requestDeadline
        );
        List<CommentAuditResult> auditResults = auditOutcome.results() != null ? auditOutcome.results() : List.of();
        if (!auditOutcome.isPassed()) {
            String reason = auditOutcome.failureReason();
            if (CommentConstants.REASON_CONTENT_REJECTED.equals(reason)) {
                handleAuditRejected(resolvedActor, scene, input, auditResults);
            }
            CommentErrorCode errorCode = CommentErrorCode.fromReason(reason);
            throw (errorCode != null ? errorCode : CommentErrorCode.AUDIT_UNAVAILABLE).toException();
        }

        // 4. 审核通过，执行严格锁序写事务
        return publishNormalized(resolvedActor, scene, input, auditResults);
    }

    private void precheckFeaturedOpportunity(String scene, NormalizedCreate input) {
        txManager.executeRead(() -> {
            CommentPostCheckProjection post = postStateMapper.selectPostCheck(input.postId(), input.audience(), true);
            if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }
            if (!post.isCommentsEnabled()) {
                throw CommentErrorCode.COMMENTS_DISABLED.toException();
            }
            if (opportunityMapper.existsOpportunity(scene, input.postId(), input.actorId())) {
                throw CommentErrorCode.OPPORTUNITY_CONSUMED.toException();
            }
            return null;
        });
    }

    private void handleAuditRejected(
            CommentActor actor,
            String scene,
            NormalizedCreate input,
            List<CommentAuditResult> auditResults
    ) {
        Instant now = Instant.now();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        String policyVersion = settingsManager.auditPolicyVersion(scene);
        boolean featured = CommentScene.isFeatured(scene);

        if (featured) {
            // 精选频道审核拒绝时必须消耗本帖一次性发评机会并留存审核日志
            txManager.executeWrite(() -> {
                CommentSceneSettingEntity sceneSetting = sceneSettingMapper.lockBySceneForShare(scene);
                if (sceneSetting != null && !Boolean.TRUE.equals(sceneSetting.getEnabled())) {
                    throw CommentErrorCode.COMMENTS_DISABLED.toException();
                }
                CommentPostCheckProjection post = postStateMapper.lockPostForShare(input.postId(), input.audience(), true);
                if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                    throw CommentErrorCode.POST_UNAVAILABLE.toException();
                }
                if (!post.isCommentsEnabled()) {
                    throw CommentErrorCode.COMMENTS_DISABLED.toException();
                }
                int inserted = opportunityMapper.insertIgnoreConflict(scene, input.postId(), actor.getId(), nowUtc);
                if (inserted == 0) {
                    throw CommentErrorCode.OPPORTUNITY_CONSUMED.toException();
                }
                persistAuditRecords(scene, input.postId(), null, actor.getId(), input.clientRequestId(), policyVersion, auditResults, nowUtc);
                return null;
            });
            throw CommentErrorCode.CONTENT_REJECTED.toException();
        }

        // 主发现流审核拒绝仅尽力留存审核记录，不影响返回 content_rejected
        try {
            txManager.executeWrite(() -> {
                persistAuditRecords(scene, input.postId(), null, actor.getId(), input.clientRequestId(), policyVersion, auditResults, nowUtc);
                return null;
            });
        } catch (RuntimeException ex) {
            log.warn("主发现流拒审记录落库失败 postId={}, userId={}: {}", input.postId(), actor.getId(), ex.getMessage());
        }
        throw CommentErrorCode.CONTENT_REJECTED.toException();
    }

    private CommentCreatedVO replayNormalized(CommentActor actor, String scene, NormalizedCreate input) {
        return txManager.executeRead(() -> {
            CommentPostCheckProjection post = postStateMapper.selectPostCheck(input.postId(), input.audience(), false);
            if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }
            CommentEntity stored = commentMapper.selectByRequest(scene, actor.getId(), input.clientRequestId());
            if (stored == null) {
                return null;
            }
            verifyReplayHash(stored, input);
            return buildCreatedVO(stored, actor, scene, false);
        });
    }

    private CommentCreatedVO publishNormalized(
            CommentActor actor,
            String scene,
            NormalizedCreate input,
            List<CommentAuditResult> auditResults
    ) {
        boolean featured = CommentScene.isFeatured(scene);
        Instant now = Instant.now();
        long nowSec = now.getEpochSecond();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        String policyVersion = settingsManager.auditPolicyVersion(scene);
        FeaturedAnonymousIdentityManager.SceneRuntime runtime = featured
                ? settingsManager.resolveSceneRuntime(scene)
                : null;

        PublishTxResult txResult = txManager.executeWrite(() -> {
            // 1. 严格锁序第一步：共享锁场景配置
            CommentSceneSettingEntity sceneSetting = sceneSettingMapper.lockBySceneForShare(scene);
            if (sceneSetting != null && !Boolean.TRUE.equals(sceneSetting.getEnabled())) {
                throw CommentErrorCode.COMMENTS_DISABLED.toException();
            }
            if (!featured && input.anonymous()
                    && (sceneSetting == null || !Boolean.TRUE.equals(sceneSetting.getNewAnonymousEnabled()))) {
                throw CommentErrorCode.ANONYMOUS_DISABLED.toException();
            }

            // 2. 严格锁序第二步：共享锁帖子行
            CommentPostCheckProjection post = postStateMapper.lockPostForShare(input.postId(), input.audience(), featured);
            if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }
            if (featured && !post.isCommentsEnabled()) {
                throw CommentErrorCode.COMMENTS_DISABLED.toException();
            }

            // 3. 严格锁序第三步：确保并排他锁帖子评论状态行
            postStateMapper.insertIgnoreConflict(scene, input.postId(), nowUtc, nowUtc);
            CommentPostStateEntity postState = postStateMapper.lockStateForUpdate(scene, input.postId());
            if (postState == null) {
                throw CommentErrorCode.INTERNAL_ERROR.toException();
            }

            // 4. 锁内幂等二次复核
            CommentEntity existing = commentMapper.selectByRequest(scene, actor.getId(), input.clientRequestId());
            if (existing != null) {
                verifyReplayHash(existing, input);
                return new PublishTxResult(existing, true);
            }

            // 5. 精选频道唯一消耗发评机会
            if (featured) {
                int oppInserted = opportunityMapper.insertIgnoreConflict(scene, input.postId(), actor.getId(), nowUtc);
                if (oppInserted == 0) {
                    throw CommentErrorCode.OPPORTUNITY_CONSUMED.toException();
                }
            }

            // 6. 校验父评论并计算层级与根评论 ID
            CommentEntity parent = null;
            int level = 0;
            long resolvedRootId = 0L;
            if (!featured && input.parentId() > 0L) {
                parent = commentMapper.selectActiveParent(scene, input.postId(), input.parentId());
                if (parent == null) {
                    throw CommentErrorCode.PARENT_UNAVAILABLE.toException();
                }
                resolvedRootId = (parent.getRootId() != null && parent.getRootId() > 0L)
                        ? parent.getRootId()
                        : parent.getId();
                int parentLevel = parent.getLevel() != null ? parent.getLevel() : 0;
                level = Math.min(parentLevel + 1, 2);
            }

            // 7. 分配匿名身份（主发现流按帖复用递增匿名编号；精选频道按词库生成四元组昵称与头像键）
            Long anonymousNo = null;
            String anonymousNickname = "";
            String anonymousAvatarKey = "";
            if (input.anonymous()) {
                if (featured) {
                    FeaturedAnonymousIdentityManager.AnonymousIdentity generated =
                            anonymousIdentityManager.generateIdentity(runtime);
                    anonymousNickname = generated.nickname();
                    anonymousAvatarKey = generated.avatarKey();
                } else {
                    List<Long> existingNos = commentMapper.selectDistinctAnonymousNos(scene, input.postId(), actor.getId());
                    if (existingNos != null && !existingNos.isEmpty() && existingNos.getFirst() != null && existingNos.getFirst() > 0L) {
                        anonymousNo = existingNos.getFirst();
                    } else {
                        long expectedNo = postState.getLastAllocatedNo() != null ? postState.getLastAllocatedNo() : 0L;
                        long nextNo = expectedNo + 1L;
                        int casUpdated = postStateMapper.updateLastAllocatedNoCas(postState.getId(), expectedNo, nextNo);
                        if (casUpdated != 1) {
                            throw CommentErrorCode.BUSY_RETRY_LATER.toException();
                        }
                        anonymousNo = nextNo;
                    }
                }
            }

            // 8. 锁内单调分配评论主键（保障 cutoffId / snapshotId 单调不变式）
            Long nextId = commentMapper.nextCommentId();
            if (nextId == null || nextId <= 0L) {
                throw CommentErrorCode.INTERNAL_ERROR.toException();
            }
            long finalRootId = input.parentId() == 0L ? nextId : resolvedRootId;

            CommentEntity entity = new CommentEntity();
            entity.setId(nextId);
            entity.setScene(scene);
            entity.setPostId(input.postId());
            entity.setParentId(input.parentId() > 0L ? input.parentId() : null);
            entity.setRootId(finalRootId);
            entity.setLevel(level);
            entity.setAuthorId(actor.getId());
            entity.setAuthorSpaceId(actor.getSpaceId());
            entity.setAuthorName(actor.getName() != null ? actor.getName() : "");
            entity.setAuthorSpaceName(actor.getSpaceName() != null ? actor.getSpaceName() : "");
            entity.setAuthorAvatarUrl(actor.getAvatarUrl() != null ? actor.getAvatarUrl() : "");
            entity.setAnonymous(input.anonymous());
            entity.setAnonymousNo(anonymousNo);
            entity.setAnonymousNickname(anonymousNickname);
            entity.setAnonymousAvatarKey(anonymousAvatarKey);
            entity.setContent(input.content());
            entity.setClientRequestId(input.clientRequestId());
            entity.setRequestHash(input.hashPair().current());
            entity.setStatus(featured ? CommentConstants.STATUS_PENDING_SELECTION : CommentConstants.STATUS_PUBLISHED);
            entity.setManageVersion(0L);
            entity.setPublishedAt(nowSec);
            entity.setSelectedAt(null);
            entity.setDeletedAt(null);
            entity.setDeletedBy(null);
            entity.setFeatured(Boolean.FALSE);
            entity.setCreatedAt(nowUtc);
            entity.setUpdatedAt(nowUtc);
            entity.setDeleted(0);

            int inserted = commentMapper.insertIgnoreConflict(entity);
            if (inserted == 0) {
                CommentEntity winner = commentMapper.selectByRequest(scene, actor.getId(), input.clientRequestId());
                if (winner == null) {
                    throw CommentErrorCode.INTERNAL_ERROR.toException();
                }
                verifyReplayHash(winner, input);
                return new PublishTxResult(winner, true);
            }

            CommentExtEntity ext = new CommentExtEntity();
            ext.setScene(scene);
            ext.setCommentId(nextId);
            ext.setPostId(input.postId());
            ext.setLikeCount(0L);
            ext.setDirectReplyCount(0L);
            ext.setLikeReachedAt(nowUtc);
            ext.setCreatedAt(nowUtc);
            ext.setUpdatedAt(nowUtc);
            ext.setDeleted(0);
            commentExtMapper.insert(ext);

            if (!featured) {
                postStateMapper.incrementCounts(scene, input.postId(), 1, input.parentId() == 0L ? 1 : 0, nowUtc);
                if (input.parentId() > 0L) {
                    commentExtMapper.incrementDirectReplyCount(scene, input.parentId(), nowUtc);
                }
                if (parent != null && parent.getAuthorId() != null && parent.getAuthorId() != actor.getId()) {
                    InteractionReminderEntity reminder = new InteractionReminderEntity();
                    reminder.setScene(scene);
                    reminder.setType(CommentConstants.REMINDER_TYPE_REPLY);
                    reminder.setRecipientId(parent.getAuthorId());
                    reminder.setActorId(actor.getId());
                    reminder.setPostId(input.postId());
                    reminder.setSourceCommentId(nextId);
                    reminder.setParentCommentId(parent.getId());
                    reminder.setRootCommentId(finalRootId);
                    reminder.setActorName(actor.getName() != null ? actor.getName() : "");
                    reminder.setActorAnonymous(input.anonymous());
                    reminder.setActorAnonymousNo(anonymousNo);
                    reminder.setCreatedAt(nowUtc);
                    reminder.setUpdatedAt(nowUtc);
                    reminder.setDeleted(0);
                    reminderMapper.insertIgnoreConflict(reminder);
                }
            }

            persistAuditRecords(scene, input.postId(), nextId, actor.getId(), input.clientRequestId(), policyVersion, auditResults, nowUtc);
            return new PublishTxResult(entity, false);
        });

        CommentEntity saved = txResult.comment();
        if (!featured && !txResult.replayed()) {
            OffsetDateTime publishedAt = saved.getPublishedAt() != null && saved.getPublishedAt() > 0L
                    ? OffsetDateTime.ofInstant(Instant.ofEpochSecond(saved.getPublishedAt()), ZoneOffset.UTC)
                    : OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
            notifyScorePublishedSafely(
                    saved.getId(),
                    saved.getPostId(),
                    saved.getAuthorId() != null ? saved.getAuthorId() : actor.getId(),
                    saved.getAuthorSpaceId() != null ? saved.getAuthorSpaceId() : actor.getSpaceId(),
                    publishedAt
            );
        }
        return buildCreatedVO(saved, actor, scene, featured);
    }

    private void persistAuditRecords(
            String scene,
            long postId,
            Long commentId,
            long authorId,
            String clientRequestId,
            String policyVersion,
            List<CommentAuditResult> auditResults,
            LocalDateTime nowUtc
    ) {
        if (auditResults == null || auditResults.isEmpty()) {
            return;
        }
        String executionId = UUID.randomUUID().toString();
        List<CommentAuditRecordEntity> entities = new ArrayList<>(auditResults.size());
        for (CommentAuditResult r : auditResults) {
            if (r == null) {
                continue;
            }
            CommentAuditRecordEntity entity = new CommentAuditRecordEntity();
            entity.setScene(scene);
            entity.setExecutionId(executionId);
            entity.setActorId(authorId);
            entity.setClientRequestId(clientRequestId);
            // 表结构 tbl_community_comment_audit_records.comment_id 为 NOT NULL DEFAULT 0，未发布拒审路径统一落 0
            entity.setCommentId(commentId != null ? commentId : 0L);
            entity.setProvider(r.provider() != null ? r.provider() : "");
            entity.setResult(r.decision() != null ? r.decision() : "error");
            entity.setProviderRequestId(r.requestId() != null ? r.requestId() : "");
            entity.setModelVersion(r.modelVersion() != null ? r.modelVersion() : "");
            entity.setReasonCode(r.reason() != null ? r.reason() : "");
            entity.setLatencyMs(Math.max(r.latencyMs(), 0));
            entity.setPolicyVersion(policyVersion != null ? policyVersion : "v1");
            entity.setCreatedAt(nowUtc);
            entity.setUpdatedAt(nowUtc);
            entity.setDeleted(0);
            entities.add(entity);
        }
        if (!entities.isEmpty()) {
            auditRecordMapper.insertBatch(entities);
        }
    }

    private NormalizedCreate normalizeCreateInput(CommentActor actor, String scene, CreateCommentReqDTO req) {
        if (actor == null || actor.getId() <= 0L) {
            throw CommentErrorCode.UNAUTHENTICATED.toException();
        }
        if (req == null || req.getPostId() == null || req.getPostId() <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        int audience = CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        CommentSettingsSnapshot settings = settingsManager.settingsFor(scene);
        if (settings.sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        if (!settings.submitEnabled()) {
            throw CommentErrorCode.COMMENTS_DISABLED.toException();
        }

        boolean featured = CommentScene.isFeatured(scene);
        long parentId = req.parentIdOrZero();
        if (parentId < 0L || (featured && parentId > 0L)) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }

        boolean anonymous = req.anonymousFlag();
        String rawReqId = req.clientRequestIdOrEmpty().trim();
        String clientRequestId;
        if (featured) {
            FeaturedAnonymousIdentityManager.SceneRuntime runtime = settingsManager.resolveSceneRuntime(scene);
            anonymousIdentityManager.validateFeaturedSubmit(runtime, anonymous);
            clientRequestId = rawReqId.isEmpty() ? UUID.randomUUID().toString() : requireValidUuid(rawReqId);
        } else {
            clientRequestId = requireValidUuid(rawReqId);
        }

        String normalizedContent = CommentContentRules.normalizeContent(req.getContent(), settings.contentMax());
        CommentContentRules.RequestHashPair hashPair = CommentContentRules.requestHashes(
                scene, req.getPostId(), parentId, normalizedContent, anonymous);
        return new NormalizedCreate(
                actor.getId(),
                req.getPostId(),
                parentId,
                normalizedContent,
                clientRequestId,
                anonymous,
                audience,
                hashPair
        );
    }

    private static void verifyReplayHash(CommentEntity stored, NormalizedCreate input) {
        boolean storedAnon = Boolean.TRUE.equals(stored.getAnonymous());
        boolean matched = CommentContentRules.requestHashMatches(
                stored.getRequestHash(),
                storedAnon,
                input.hashPair().current(),
                input.hashPair().legacy(),
                input.anonymous()
        );
        if (!matched) {
            throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException();
        }
    }

    private CommentCreatedVO buildCreatedVO(CommentEntity entity, CommentActor actor, String scene, boolean featured) {
        long id = entity.getId() != null ? entity.getId() : 0L;
        long postId = entity.getPostId() != null ? entity.getPostId() : 0L;
        long parentId = entity.getParentId() != null ? entity.getParentId() : 0L;
        long rootId = entity.getRootId() != null ? entity.getRootId() : id;
        int level = entity.getLevel() != null ? entity.getLevel() : 0;
        long createdAt = entity.getCreatedAt() != null
                ? entity.getCreatedAt().toInstant(ZoneOffset.UTC).getEpochSecond()
                : 0L;
        long publishedAt = entity.getPublishedAt() != null ? entity.getPublishedAt() : 0L;
        int statusCode = entity.getStatus() != null ? entity.getStatus() : CommentConstants.STATUS_PUBLISHED;

        if (featured) {
            FeaturedCommentCreatedVO vo = new FeaturedCommentCreatedVO();
            vo.setCommentId(id);
            vo.setPostId(postId);
            vo.setParentId(parentId);
            vo.setRootId(rootId);
            vo.setLevel(level);
            vo.setStatus(CommentStatus.featuredNameOf(statusCode));
            vo.setCreatedAt(createdAt);
            vo.setPublishedAt(publishedAt);
            vo.setScene(scene);
            vo.setOpportunity(new CommentOpportunityVO(false, id));
            return vo;
        }

        boolean anon = Boolean.TRUE.equals(entity.getAnonymous());
        CommentViewVO view = new CommentViewVO();
        view.setId(id);
        view.setPostId(postId);
        view.setParentId(parentId);
        view.setRootId(rootId);
        view.setLevel(level);
        view.setScene(scene);
        view.setAuthor(CommentAuthorPresenter.presentDiscoverCommentAuthor(entity, actor.getId()));
        view.setContent(entity.getContent() != null ? entity.getContent() : "");
        view.setCreatedAt(createdAt);
        view.setPublishedAt(publishedAt);
        view.setCanDelete(true);
        view.setCanReply(true);
        view.setCanLike(true);
        view.setMine(true);
        view.setAnonymous(anon);
        view.setStatus("published");
        view.setVisibility("public");
        if (anon && entity.getAnonymousNo() != null && entity.getAnonymousNo() > 0L) {
            view.setAnonymousNo(Long.toString(entity.getAnonymousNo()));
        }

        DiscoverCommentCreatedVO vo = new DiscoverCommentCreatedVO();
        vo.setAnonymous(anon);
        if (anon && entity.getAnonymousNo() != null && entity.getAnonymousNo() > 0L) {
            vo.setAnonymousNo(Long.toString(entity.getAnonymousNo()));
        }
        vo.setComment(view);
        vo.setCommentId(id);
        vo.setPostId(postId);
        vo.setParentId(parentId);
        vo.setRootId(rootId);
        vo.setLevel(level);
        vo.setStatus("published");
        vo.setCreatedAt(createdAt);
        vo.setPublishedAt(publishedAt);
        vo.setScene(scene);
        return vo;
    }

    private void notifyScorePublishedSafely(
            long commentId,
            long postId,
            long userId,
            long spaceId,
            OffsetDateTime publishedAt
    ) {
        if (scoreReconcileHook == null) {
            return;
        }
        try {
            scoreReconcileHook.onCommentPublished(commentId, postId, userId, spaceId, publishedAt);
        } catch (RuntimeException ex) {
            log.warn("发评后触发贡献积分对账失败 commentId={}: {}", commentId, ex.getMessage());
        }
    }

    private void notifyScoreRemovedSafely(long commentId, OffsetDateTime occurredAt) {
        if (scoreReconcileHook == null) {
            return;
        }
        try {
            scoreReconcileHook.onCommentRemoved(commentId, occurredAt);
        } catch (RuntimeException ex) {
            log.warn("删评后触发贡献积分回滚失败 commentId={}: {}", commentId, ex.getMessage());
        }
    }

    private static String requireValidUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        try {
            return UUID.fromString(raw.trim()).toString();
        } catch (IllegalArgumentException ex) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
    }

    private record NormalizedCreate(
            long actorId,
            long postId,
            long parentId,
            String content,
            String clientRequestId,
            boolean anonymous,
            int audience,
            CommentContentRules.RequestHashPair hashPair
    ) {
    }

    private record PublishTxResult(CommentEntity comment, boolean replayed) {
    }

    private record DeleteTxResult(long removedPublicCount, boolean shouldNotifyScore) {
    }
}
