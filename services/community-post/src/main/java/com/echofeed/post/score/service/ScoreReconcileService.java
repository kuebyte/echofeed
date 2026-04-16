package com.echofeed.post.score.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.common.CommentFeaturedHook;
import com.echofeed.post.common.PostFeaturedHook;
import com.echofeed.post.common.ScoreReconcileHook;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.score.entity.ScoreCommentRow;
import com.echofeed.post.score.entity.ScoreContentFeatureRow;
import com.echofeed.post.score.entity.ScoreContentStateEntity;
import com.echofeed.post.score.entity.ScorePostRow;
import com.echofeed.post.score.enums.ScoreContentType;
import com.echofeed.post.score.enums.ScoreSource;
import com.echofeed.post.score.manager.ScoreCalculationManager;
import com.echofeed.post.score.manager.ScoreCalculationManager.ContentFacts;
import com.echofeed.post.score.manager.ScoreCalculationManager.PlannedChange;
import com.echofeed.post.score.mapper.ScoreContentMapper;
import com.echofeed.post.score.mapper.ScoreContentStateMapper;
import com.echofeed.post.score.mapper.ScoreLedgerMapper;
import com.echofeed.post.score.util.ScoreTimeHelper;
import com.echofeed.post.score.vo.FeatureVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 贡献积分写路径与对账核心服务（实现 {@link ScoreReconcileHook}）：
 * <ul>
 *     <li>{@link #setFeatured} 将精选主表更新与积分对账收口于同一事务，提交后经 {@code afterCommit} 触发跨模块通知；</li>
 *     <li>单内容对账命中并发冲突时执行有限次退避重试；</li>
 *     <li>全量对账采用游标批量分片（每批 200 条）预加载事实与状态，消除 3N 串行 SQL 且严禁事务内调用远程 RPC。</li>
 * </ul>
 */
@Slf4j
@Service
public class ScoreReconcileService implements ScoreReconcileHook {

    static final int RECONCILE_BATCH_SIZE = 200;
    static final int MAX_CONFLICT_RETRIES = 3;
    private static final long CONFLICT_BACKOFF_BASE_MS = 20L;

    private final ScoreContentMapper contentMapper;
    private final ScoreContentStateMapper stateMapper;
    private final ScoreLedgerMapper ledgerMapper;
    private final ScoreCalculationManager calculationManager;
    private final PostTransactionHelper txHelper;
    private final PostFeaturedHook postFeaturedHook;
    private final CommentFeaturedHook commentFeaturedHook;

    public ScoreReconcileService(
            ScoreContentMapper contentMapper,
            ScoreContentStateMapper stateMapper,
            ScoreLedgerMapper ledgerMapper,
            ScoreCalculationManager calculationManager,
            PostTransactionHelper txHelper,
            @Nullable PostFeaturedHook postFeaturedHook,
            @Nullable CommentFeaturedHook commentFeaturedHook
    ) {
        this.contentMapper = contentMapper;
        this.stateMapper = stateMapper;
        this.ledgerMapper = ledgerMapper;
        this.calculationManager = calculationManager;
        this.txHelper = txHelper != null ? txHelper : PostTransactionHelper.noOp();
        this.postFeaturedHook = postFeaturedHook;
        this.commentFeaturedHook = commentFeaturedHook;
    }

    @Override
    public void onPostPublished(long postId, long userId, long spaceId, OffsetDateTime publishedAt) {
        reconcileQuiet(ScoreContentType.POST, postId);
    }

    @Override
    public void onPostRemoved(long postId, OffsetDateTime occurredAt) {
        reconcileQuiet(ScoreContentType.POST, postId);
    }

    @Override
    public void onCommentPublished(long commentId, long postId, long userId, long spaceId, OffsetDateTime publishedAt) {
        reconcileQuiet(ScoreContentType.COMMENT, commentId);
    }

    @Override
    public void onCommentRemoved(long commentId, OffsetDateTime occurredAt) {
        reconcileQuiet(ScoreContentType.COMMENT, commentId);
        reconcileDeletedComments();
    }

    /**
     * 评论域写操作成功后的通用回调（按场景与是否删除分发）。
     */
    public void onCommentChanged(String scene, long commentId, boolean deleted) {
        if (!PostConstants.SCENE_DISCOVER.equals(scene)) {
            return;
        }
        if (deleted) {
            reconcileDeletedComments();
            return;
        }
        reconcileQuiet(ScoreContentType.COMMENT, commentId);
    }

    /**
     * 精选或取消精选帖子/评论（与置顶独立）：主表更新与单内容对账同事务原子提交，提交后触发跨模块通知。
     */
    @Transactional(rollbackFor = Exception.class)
    public FeatureVO setFeatured(ScoreContentType type, long contentId, boolean featured) {
        if (type == null || contentId <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid id");
        }
        Instant actionTime = calculationManager.now();
        LocalDate actionMonth = ScoreTimeHelper.monthOf(actionTime);
        int updated = (type == ScoreContentType.POST)
                ? contentMapper.updatePostFeatured(contentId, featured, actionTime, actionMonth)
                : contentMapper.updateCommentFeatured(contentId, featured, actionTime, actionMonth);
        if (updated <= 0) {
            throw new BusinessException(
                    HttpStatus.NOT_FOUND.value(), PostErrorCode.POST_NOT_FOUND.getCode(),
                    "content not found or not featurable", null);
        }

        // 同事务内原子执行对账，禁止吞异常导致主表与积分账本割裂
        reconcileSingleInTx(type, contentId, actionTime);

        Instant firstFeaturedAt = queryFirstFeaturedAt(type, contentId);
        Long firstFeaturedAtSec = firstFeaturedAt != null ? firstFeaturedAt.getEpochSecond() : null;
        OffsetDateTime hookTime = (firstFeaturedAt != null ? firstFeaturedAt : actionTime)
                .atZone(ScoreTimeHelper.ZONE).toOffsetDateTime();
        txHelper.afterCommit(() -> notifyFeaturedChanged(type, contentId, featured, hookTime));
        return new FeatureVO(contentId, featured, firstFeaturedAtSec);
    }

    /**
     * 将单条内容的积分状态校正至与当前事实一致（完全幂等，并发冲突时有限次退避重试）。
     */
    public void reconcile(ScoreContentType type, long contentId) {
        if (!calculationManager.isEnabled() || type == null || contentId <= 0L) {
            return;
        }
        for (int attempt = 1; attempt <= MAX_CONFLICT_RETRIES; attempt++) {
            try {
                txHelper.executeVoid(() -> reconcileSingleInTx(type, contentId, calculationManager.now()));
                return;
            } catch (ScoreConcurrentException ex) {
                if (attempt >= MAX_CONFLICT_RETRIES) {
                    throw ex;
                }
                log.debug("积分对账命中并发冲突，准备退避重试 type={} id={} attempt={}/{}: {}",
                        type, contentId, attempt, MAX_CONFLICT_RETRIES, ex.getMessage());
                backoffOnConflict(attempt);
            }
        }
    }

    /**
     * 写操作成功后的静默对账：异常仅记录告警日志，不阻断主业务流程。
     */
    public void reconcileQuiet(ScoreContentType type, long contentId) {
        try {
            reconcile(type, contentId);
        } catch (Exception ex) {
            log.warn("积分静默对账失败 type={} id={}: {}", type, contentId, ex.getMessage());
        }
    }

    /**
     * 分批校正已删除但积分状态尚未终结的评论（处理父评论级联软删子回复场景）。
     */
    public void reconcileDeletedComments() {
        if (!calculationManager.isEnabled()) {
            return;
        }
        List<Long> ids;
        try {
            ids = stateMapper.selectDeletedCommentsStillScored();
        } catch (Exception ex) {
            log.warn("查询已删除未终结计分评论失败: {}", ex.getMessage());
            return;
        }
        if (ids == null || ids.isEmpty()) {
            return;
        }
        Instant startAt = calculationManager.startAt();
        for (int i = 0; i < ids.size(); i += RECONCILE_BATCH_SIZE) {
            List<Long> chunk = ids.subList(i, Math.min(i + RECONCILE_BATCH_SIZE, ids.size()));
            List<ScoreCommentRow> comments = contentMapper.selectCommentRowsByIds(chunk);
            reconcileBatchRows(
                    ScoreContentType.COMMENT, "comment", comments,
                    ScoreCommentRow::getId, ScoreCalculationManager::commentScoreFacts, startAt, false);
        }
    }

    /**
     * 批次快照前游标分片全量对账全部创作者帖子与主发现流评论（消除 3N 串行 SQL，遇并发冲突自动退避重试）。
     */
    public void reconcileAll() {
        if (!calculationManager.isEnabled()) {
            return;
        }
        Instant startAt = calculationManager.startAt();
        reconcileCursorBatches(ScoreContentType.POST, "post",
                afterId -> contentMapper.selectCreatorPostBatch(afterId, RECONCILE_BATCH_SIZE),
                ScorePostRow::getId, (row, now) -> ScoreCalculationManager.postScoreFacts(row, startAt, now), startAt);
        reconcileCursorBatches(ScoreContentType.COMMENT, "comment",
                afterId -> contentMapper.selectDiscoverCommentBatch(afterId, RECONCILE_BATCH_SIZE),
                ScoreCommentRow::getId, ScoreCalculationManager::commentScoreFacts, startAt);
    }

    private <T> void reconcileCursorBatches(ScoreContentType type, String label, Function<Long, List<T>> batchLoader,
            Function<T, Long> idExtractor, BiFunction<T, Instant, ContentFacts> factsBuilder, Instant startAt) {
        long afterId = 0L;
        while (true) {
            List<T> batch;
            try {
                batch = batchLoader.apply(afterId);
            } catch (Exception ex) {
                throw new IllegalStateException("list " + label + "s for score reconciliation: " + ex.getMessage(), ex);
            }
            if (batch == null || batch.isEmpty()) {
                break;
            }
            long maxId = reconcileBatchRows(type, label, batch, idExtractor, factsBuilder, startAt, true);
            if (maxId <= afterId || batch.size() < RECONCILE_BATCH_SIZE) {
                break;
            }
            afterId = maxId;
        }
    }

    private <T> long reconcileBatchRows(ScoreContentType type, String label, List<T> batch,
            Function<T, Long> idExtractor, BiFunction<T, Instant, ContentFacts> factsBuilder, Instant startAt, boolean failFast) {
        if (batch == null || batch.isEmpty()) {
            return 0L;
        }
        List<Long> ids = new ArrayList<>(batch.size());
        long maxId = 0L;
        for (T row : batch) {
            Long id = row != null ? idExtractor.apply(row) : null;
            if (id != null && id > 0L) {
                ids.add(id);
                maxId = Math.max(maxId, id);
            }
        }
        Map<Long, Map<ScoreSource, ScoreContentStateEntity>> stateGroups = loadStatesGrouped(type, ids);
        Instant now = calculationManager.now();
        for (T row : batch) {
            Long id = row != null ? idExtractor.apply(row) : null;
            if (id == null || id <= 0L) {
                continue;
            }
            List<PlannedChange> changes = ScoreCalculationManager.planChanges(
                    factsBuilder.apply(row, now), stateGroups.get(id), startAt);
            if (changes.isEmpty()) {
                continue;
            }
            try {
                applyPlannedOrRetry(type, id, changes, now);
            } catch (RuntimeException ex) {
                if (failFast) {
                    throw new IllegalStateException("reconcile " + label + " " + id + ": " + ex.getMessage(), ex);
                }
                log.warn("批量补偿对账失败 type={} id={}: {}", type, id, ex.getMessage());
            }
        }
        return maxId;
    }

    private void applyPlannedOrRetry(ScoreContentType type, long contentId, List<PlannedChange> changes, Instant now) {
        try {
            txHelper.executeVoid(() -> applyChangesInTx(type, contentId, changes, now));
        } catch (ScoreConcurrentException ex) {
            backoffOnConflict(1);
            reconcile(type, contentId);
        }
    }

    private void reconcileSingleInTx(ScoreContentType type, long contentId, Instant now) {
        if (!calculationManager.isEnabled() || type == null || contentId <= 0L) {
            return;
        }
        Instant startAt = calculationManager.startAt();
        ContentFacts facts = loadFacts(type, contentId, startAt, now);
        List<ScoreContentStateEntity> rows = stateMapper.selectList(
                new LambdaQueryWrapper<ScoreContentStateEntity>()
                        .eq(ScoreContentStateEntity::getContentType, type.getCode())
                        .eq(ScoreContentStateEntity::getContentId, contentId)
                        .orderByAsc(ScoreContentStateEntity::getSource));
        List<PlannedChange> changes = ScoreCalculationManager.planChanges(
                facts, ScoreCalculationManager.indexStatesBySource(rows), startAt);
        applyChangesInTx(type, contentId, changes, now);
    }

    private void applyChangesInTx(ScoreContentType type, long contentId, List<PlannedChange> changes, Instant now) {
        if (changes == null || changes.isEmpty()) {
            return;
        }
        for (PlannedChange change : changes) {
            if (ledgerMapper.insertIdempotent(change.toLedgerEntity(type, contentId, now)) == 0) {
                throw new ScoreConcurrentException("积分账本幂等键并发冲突: " + change.idempotencyKey());
            }
            int stateAffected = change.insert()
                    ? stateMapper.insertIdempotent(change.toNewStateEntity(type, contentId, now))
                    : stateMapper.updateStatusWithVersion(type.getCode(), contentId, change.source().getCode(),
                            change.prevVersion(), change.newStatus().getCode(), now);
            if (stateAffected == 0) {
                throw new ScoreConcurrentException(
                        "积分状态行并发变更: type=" + type.getCode() + ", id=" + contentId + ", source=" + change.source().getCode());
            }
        }
    }

    private ContentFacts loadFacts(ScoreContentType type, long contentId, Instant startAt, Instant now) {
        if (type == ScoreContentType.POST) {
            ScorePostRow post = contentMapper.selectPostRow(contentId);
            return post != null ? ScoreCalculationManager.postScoreFacts(post, startAt, now)
                    : new ContentFacts(type, contentId, false, false, false, 0L, "", 0L, "", null, null, null);
        }
        ScoreCommentRow comment = contentMapper.selectCommentRow(contentId);
        return comment != null ? ScoreCalculationManager.commentScoreFacts(comment, now)
                : new ContentFacts(type, contentId, false, false, false, 0L, "", 0L, "", null, null, null);
    }

    private Map<Long, Map<ScoreSource, ScoreContentStateEntity>> loadStatesGrouped(ScoreContentType type, List<Long> contentIds) {
        if (contentIds == null || contentIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return ScoreCalculationManager.groupStatesByContent(stateMapper.selectList(
                new LambdaQueryWrapper<ScoreContentStateEntity>()
                        .eq(ScoreContentStateEntity::getContentType, type.getCode())
                        .in(ScoreContentStateEntity::getContentId, contentIds)
                        .orderByAsc(ScoreContentStateEntity::getContentId, ScoreContentStateEntity::getSource)));
    }

    private Instant queryFirstFeaturedAt(ScoreContentType type, long contentId) {
        try {
            List<ScoreContentFeatureRow> rows = (type == ScoreContentType.POST)
                    ? contentMapper.selectPostContentFeatures(List.of(contentId))
                    : contentMapper.selectCommentContentFeatures(List.of(contentId));
            if (rows != null) {
                for (ScoreContentFeatureRow row : rows) {
                    if (row != null && Long.valueOf(contentId).equals(row.getId()) && row.getFirstFeaturedAt() != null) {
                        return row.getFirstFeaturedAt();
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("读取内容首次精选时间失败 type={} id={}: {}", type, contentId, ex.getMessage());
        }
        return null;
    }

    private void notifyFeaturedChanged(ScoreContentType type, long contentId, boolean featured, OffsetDateTime featuredAt) {
        try {
            if (type == ScoreContentType.POST && postFeaturedHook != null) {
                postFeaturedHook.onPostFeaturedChanged(contentId, featured, featuredAt);
            } else if (type == ScoreContentType.COMMENT && commentFeaturedHook != null) {
                commentFeaturedHook.onCommentFeaturedChanged(contentId, featured, featuredAt);
            }
        } catch (Exception ex) {
            log.warn("通知精选变更钩子失败 type={} id={}: {}", type, contentId, ex.getMessage());
        }
    }

    private static void backoffOnConflict(int attempt) {
        LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(CONFLICT_BACKOFF_BASE_MS * Math.max(attempt, 1)));
    }
}
