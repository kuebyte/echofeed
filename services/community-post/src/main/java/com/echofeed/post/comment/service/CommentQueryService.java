package com.echofeed.post.comment.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.storage.ObjectStorageClient;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.converter.CommentConverter;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.dto.CommentSettingsSnapshot;
import com.echofeed.post.comment.entity.CommentEntity;
import com.echofeed.post.comment.entity.CommentPostStateEntity;
import com.echofeed.post.comment.entity.CommentSceneSettingEntity;
import com.echofeed.post.comment.entity.projection.CommentCursorQueryParam;
import com.echofeed.post.comment.entity.projection.CommentHotRowProjection;
import com.echofeed.post.comment.entity.projection.CommentOpportunityProjection;
import com.echofeed.post.comment.entity.projection.CommentPostCheckProjection;
import com.echofeed.post.comment.entity.projection.CommentRecordProjection;
import com.echofeed.post.comment.entity.projection.CommentSnapshotKeyProjection;
import com.echofeed.post.comment.entity.projection.CommentSummaryProjection;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentScene;
import com.echofeed.post.comment.enums.CommentStatus;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.echofeed.post.comment.manager.CommentTransactionManager;
import com.echofeed.post.comment.mapper.CommentMapper;
import com.echofeed.post.comment.mapper.CommentOpportunityMapper;
import com.echofeed.post.comment.mapper.CommentPostStateMapper;
import com.echofeed.post.comment.mapper.CommentSceneSettingMapper;
import com.echofeed.post.comment.util.CommentAuthorPresenter;
import com.echofeed.post.comment.util.CommentContentRules;
import com.echofeed.post.comment.util.CommentCursorPayload;
import com.echofeed.post.comment.util.CommentCursorSigner;
import com.echofeed.post.comment.util.CommentRanking;
import com.echofeed.post.comment.util.CommentScope;
import com.echofeed.post.comment.util.CommentSortKey;
import com.echofeed.post.comment.vo.CommentAdminPageVO;
import com.echofeed.post.comment.vo.CommentAuthorVO;
import com.echofeed.post.comment.vo.CommentListPayloadVO;
import com.echofeed.post.comment.vo.CommentLocateVO;
import com.echofeed.post.comment.vo.CommentOpportunityVO;
import com.echofeed.post.comment.vo.CommentPageSummaryVO;
import com.echofeed.post.comment.vo.CommentPageVO;
import com.echofeed.post.comment.vo.CommentSegmentVO;
import com.echofeed.post.comment.vo.CommentSummaryItemVO;
import com.echofeed.post.comment.vo.CommentSummaryVO;
import com.echofeed.post.comment.vo.CommentViewVO;
import com.echofeed.post.comment.vo.DiscoverCommentLocateVO;
import com.echofeed.post.comment.vo.FeaturedAuthorVO;
import com.echofeed.post.comment.vo.FeaturedCommentListVO;
import com.echofeed.post.comment.vo.FeaturedCommentLocateVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 评论读链路服务：负责评论列表、楼中楼回复列表、管理端单帖分页、精准定位与批量帖子摘要查询。
 * 所有读快照统一在 {@code REPEATABLE_READ} 事务内执行，确保置顶/热评/楼中楼/游标一致性。
 */
@Slf4j
@Service
public class CommentQueryService {

    private static final int REPLY_PREVIEW_LIMIT = 2;
    private static final int LOCATE_NEIGHBOR_LIMIT = 5;

    private final CommentMapper commentMapper;
    private final CommentPostStateMapper postStateMapper;
    private final CommentOpportunityMapper opportunityMapper;
    private final CommentSceneSettingMapper sceneSettingMapper;
    private final CommentCursorSigner cursorSigner;
    private final CommentSettingsManager settingsManager;
    private final CommentTransactionManager txManager;
    private final CommentConverter converter;
    private final ObjectStorageClient storageClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public CommentQueryService(
            CommentMapper commentMapper,
            CommentPostStateMapper postStateMapper,
            CommentOpportunityMapper opportunityMapper,
            CommentSceneSettingMapper sceneSettingMapper,
            CommentCursorSigner cursorSigner,
            CommentSettingsManager settingsManager,
            CommentTransactionManager txManager,
            CommentConverter converter,
            ObjectProvider<ObjectStorageClient> storageClientProvider,
            ObjectMapper objectMapper
    ) {
        this(
                commentMapper,
                postStateMapper,
                opportunityMapper,
                sceneSettingMapper,
                cursorSigner,
                settingsManager,
                txManager,
                converter,
                storageClientProvider != null ? storageClientProvider.getIfAvailable() : null,
                objectMapper
        );
    }

    /**
     * 供单元测试直接构造。
     */
    public CommentQueryService(
            CommentMapper commentMapper,
            CommentPostStateMapper postStateMapper,
            CommentOpportunityMapper opportunityMapper,
            CommentSceneSettingMapper sceneSettingMapper,
            CommentCursorSigner cursorSigner,
            CommentSettingsManager settingsManager,
            CommentTransactionManager txManager,
            CommentConverter converter,
            ObjectStorageClient storageClient,
            ObjectMapper objectMapper
    ) {
        this.commentMapper = commentMapper;
        this.postStateMapper = postStateMapper;
        this.opportunityMapper = opportunityMapper;
        this.sceneSettingMapper = sceneSettingMapper;
        this.cursorSigner = cursorSigner;
        this.settingsManager = settingsManager;
        this.txManager = txManager != null ? txManager : CommentTransactionManager.noOp();
        this.converter = converter != null ? converter : CommentConverter.INSTANCE;
        this.storageClient = storageClient;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
    }

    /**
     * C 端查询单帖一级评论列表（主发现流返回 {@link CommentPageVO}，精选频道返回含摘要与头像 URL 补全的 {@link FeaturedCommentListVO}）。
     */
    public CommentListPayloadVO listComments(
            CommentActor actor,
            String scene,
            long postId,
            String rawCursor,
            String rawRanking
    ) {
        if (postId <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        CommentPageResult result = listInternal(actor, scene, postId, 0L, rawCursor, rawRanking, false, 0);
        CommentPageVO page = result.page();
        if (!CommentScene.isFeatured(scene)) {
            return page;
        }
        enrichFeaturedAvatarUrls(page.getItems());
        CommentSummaryVO summaryResp = getCommentSummary(actor, scene, List.of(postId));
        CommentSummaryItemVO summaryItem = (summaryResp.getItems() != null && !summaryResp.getItems().isEmpty())
                ? summaryResp.getItems().getFirst()
                : null;

        FeaturedCommentListVO featured = new FeaturedCommentListVO();
        featured.setScene(CommentConstants.SCENE_FEATURED);
        featured.setSummary(summaryItem);
        featured.setRankingContext(page.getRankingContext());
        featured.setItems(page.getItems());
        featured.setHasMore(page.isHasAfter());
        featured.setNextCursor(page.getAfterCursor() != null ? page.getAfterCursor() : "");
        return featured;
    }

    /**
     * C 端查询主发现流二级楼中楼回复列表。
     */
    public CommentPageVO listReplies(
            CommentActor actor,
            String scene,
            long commentId,
            String rawCursor,
            String rawRanking,
            int pageSize
    ) {
        if (commentId <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        if (CommentScene.isFeatured(scene)) {
            throw CommentErrorCode.PERMISSION_DENIED.toException();
        }
        if (pageSize < 0 || pageSize > CommentConstants.MAX_REPLY_PAGE_SIZE) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        long postId = resolveRootPostId(actor, scene, commentId);
        return listInternal(actor, scene, postId, commentId, rawCursor, rawRanking, false, pageSize).page();
    }

    /**
     * 管理端查询单帖评论列表（平铺返回分页视图与帖子置顶/公开统计元信息）。
     */
    public CommentAdminPageVO listAdminPostComments(
            CommentActor actor,
            String scene,
            long postId,
            long parentId,
            String rawCursor,
            String rawRanking
    ) {
        if (postId <= 0L || parentId < 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        CommentPageResult result = listInternal(actor, scene, postId, parentId, rawCursor, rawRanking, true, 0);
        CommentAdminPageVO vo = converter.toAdminPageBase(result.page());
        vo.setPostId(postId);
        vo.setPinnedCommentId(result.pinnedCommentId());
        vo.setPublicCommentCount(result.publicCommentCount());
        vo.setPublicRootCount(result.publicRootCount());
        return vo;
    }

    /**
     * 精准定位单条评论上下文窗口（主发现流返回双段定位窗口，精选频道返回 4 字段窗口并补全头像 URL）。
     */
    public CommentLocateVO locateComment(CommentActor actor, String scene, long postId, long targetId) {
        if (postId <= 0L || targetId <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        int audience = CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        CommentSettingsSnapshot settings = settingsManager.settingsFor(scene);
        if (settings.sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        boolean featured = CommentScene.isFeatured(scene);
        Instant now = Instant.now();

        if (featured) {
            FeaturedCommentLocateVO located = locateFeatured(actor, postId, targetId, audience, settings, now);
            enrichFeaturedLocateAvatars(located);
            return located;
        }
        return locateDiscover(actor, scene, postId, targetId, audience, settings, now);
    }

    /**
     * 批量查询最多 50 篇帖子的评论摘要（公开数、开关状态及精选频道一次性机会状态）。
     */
    public CommentSummaryVO getCommentSummary(CommentActor actor, String scene, List<Long> postIds) {
        int audience = CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        CommentSettingsSnapshot settings = settingsManager.settingsFor(scene);
        if (settings.sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        if (postIds == null || postIds.isEmpty() || postIds.size() > CommentConstants.MAX_SUMMARY_POST_IDS) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        List<Long> uniqueIds = new ArrayList<>(new LinkedHashSet<>(postIds));
        for (Long id : uniqueIds) {
            if (id == null || id <= 0L) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
        }
        boolean featured = CommentScene.isFeatured(scene);

        return txManager.executeRead(() -> {
            boolean sceneEnabled = isSceneEnabledInDb(scene);
            List<CommentSummaryProjection> rows = postStateMapper.selectPostSummaries(scene, uniqueIds, audience, featured);
            Map<Long, CommentSummaryProjection> byPostId = new HashMap<>();
            if (rows != null) {
                for (CommentSummaryProjection r : rows) {
                    byPostId.put(r.getPostId(), r);
                }
            }

            Map<Long, CommentOpportunityProjection> oppByPostId = new HashMap<>();
            if (featured) {
                List<CommentOpportunityProjection> opps = opportunityMapper.selectByPostIdsAndUser(scene, uniqueIds, actor.getId());
                if (opps != null) {
                    for (CommentOpportunityProjection o : opps) {
                        oppByPostId.put(o.getPostId(), o);
                    }
                }
            }

            List<CommentSummaryItemVO> items = new ArrayList<>(uniqueIds.size());
            for (Long postId : uniqueIds) {
                CommentSummaryProjection row = byPostId.get(postId);
                boolean available = row != null && !row.isDeleted() && row.getStatus() == 1 && row.isVisible();
                CommentSummaryItemVO item = new CommentSummaryItemVO();
                item.setPostId(postId);
                if (!available) {
                    item.setStatus(CommentConstants.TARGET_UNAVAILABLE);
                    item.setCommentsEnabled(false);
                    item.setSubmitEnabled(false);
                    items.add(item);
                    continue;
                }
                item.setStatus(CommentConstants.TARGET_AVAILABLE);
                item.setPublicCommentCount(row.getPublicCommentCount());
                item.setPublicRootCount(row.getPublicRootCount());
                item.setPublicCount(row.getPublicCommentCount());
                boolean postCommentsEnabled = !featured || row.isCommentsEnabled();
                item.setCommentsEnabled(postCommentsEnabled);
                item.setSubmitEnabled(settings.submitEnabled() && sceneEnabled && postCommentsEnabled);
                if (featured) {
                    CommentOpportunityProjection opp = oppByPostId.get(postId);
                    boolean consumed = opp != null;
                    long myCommentId = consumed ? opp.getCommentId() : 0L;
                    item.setOpportunity(new CommentOpportunityVO(!consumed, myCommentId));
                    long visible = row.getPublicCommentCount() + (opp != null && opp.isVisiblePrivate() ? 1L : 0L);
                    item.setVisibleCount(visible);
                }
                items.add(item);
            }
            return new CommentSummaryVO(scene, items);
        });
    }

    // ==================== 核心只读分页与定位实现 ====================

    private long resolveRootPostId(CommentActor actor, String scene, long commentId) {
        CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        if (settingsManager.settingsFor(scene).sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        return txManager.executeRead(() -> {
            CommentEntity root = commentMapper.selectBySceneAndId(scene, commentId);
            if (root == null
                    || root.getDeleted() == null || root.getDeleted() != 0
                    || root.getStatus() == null || root.getStatus() != CommentConstants.STATUS_PUBLISHED
                    || root.getLevel() == null || root.getLevel() != 0) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }
            return root.getPostId();
        });
    }

    private CommentPageResult listInternal(
            CommentActor actor,
            String scene,
            long postId,
            long rootId,
            String rawCursor,
            String rawRanking,
            boolean admin,
            int overridePageSize
    ) {
        int audience = admin
                ? CommentScene.audienceFor(scene)
                : CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        CommentSettingsSnapshot settings = settingsManager.settingsFor(scene);
        if (!admin && settings.sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        if ((rawCursor != null && rawCursor.length() > CommentConstants.MAX_CURSOR_LEN)
                || (rawRanking != null && rawRanking.length() > CommentConstants.MAX_CURSOR_LEN)) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }

        boolean featured = CommentScene.isFeatured(scene);
        String endpoint = rootId == 0L ? "roots" : "replies";
        String view = admin ? "admin" : "public";
        CommentScope scope = new CommentScope(actor.getId(), actor.getSpaceId(), scene, postId, view);
        Instant now = Instant.now();

        CommentCursorPayload decodedCursor = null;
        CommentRanking requestedRanking = null;
        if (rawCursor != null && !rawCursor.isEmpty()) {
            decodedCursor = cursorSigner.decodeCursor(rawCursor, scope, endpoint, rootId, now);
            requestedRanking = decodedCursor.ranking();
            if (rawRanking != null && !rawRanking.isEmpty()) {
                CommentRanking explicit = cursorSigner.decodeRanking(rawRanking, scope, now);
                if (!explicit.equals(requestedRanking)) {
                    throw CommentErrorCode.INVALID_CURSOR.toException();
                }
            }
        } else if (rawRanking != null && !rawRanking.isEmpty()) {
            requestedRanking = cursorSigner.decodeRanking(rawRanking, scope, now);
        }

        int pageSize = overridePageSize > 0
                ? overridePageSize
                : (rootId == 0L ? settings.rootPageSize() : settings.replyPageSize());

        CommentCursorPayload finalCursor = decodedCursor;
        CommentRanking finalRanking = requestedRanking;

        return txManager.executeRead(() -> {
            CommentPostCheckProjection post = requireAvailablePost(postId, audience, featured, admin);
            boolean sceneEnabled = isSceneEnabledInDb(scene);
            boolean canSubmit = settings.submitEnabled() && sceneEnabled && (!featured || post.isCommentsEnabled());

            if (rootId > 0L) {
                CommentEntity root = commentMapper.selectByScenePostAndId(scene, postId, rootId);
                if (root == null
                        || root.getDeleted() == null || root.getDeleted() != 0
                        || root.getStatus() == null || root.getStatus() != CommentConstants.STATUS_PUBLISHED
                        || root.getLevel() == null || root.getLevel() != 0) {
                    throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
                }
            }

            PostSnapshot snapshot = loadPostSnapshot(scene, postId, featured);
            CommentRanking ranking = finalRanking != null
                    ? finalRanking
                    : buildRanking(scope, snapshot, now, settings.cursorTtl());

            String direction = finalCursor != null ? finalCursor.direction() : "after";
            CommentSortKey anchor = finalCursor != null ? finalCursor.anchor() : null;
            List<CommentRecordProjection> fetched = queryCursorPage(
                    scene, postId, rootId, actor.getId(), ranking, pageSize + 1, anchor, direction);

            boolean hasMoreInDir = fetched.size() > pageSize;
            List<CommentRecordProjection> slice = hasMoreInDir
                    ? new ArrayList<>(fetched.subList(0, pageSize))
                    : new ArrayList<>(fetched);
            boolean isBefore = "before".equals(direction);
            if (isBefore) {
                Collections.reverse(slice);
            }

            Map<Long, List<CommentRecordProjection>> previewsByRoot = Collections.emptyMap();
            if (rootId == 0L && !featured && !slice.isEmpty()) {
                previewsByRoot = loadReplyPreviews(scene, postId, actor.getId(), ranking, slice);
            }

            List<CommentViewVO> items = new ArrayList<>(slice.size());
            for (CommentRecordProjection rec : slice) {
                CommentViewVO vo = toCommentViewVO(rec, actor, scene, ranking, admin, canSubmit, false);
                if (rootId == 0L && !featured) {
                    List<CommentRecordProjection> previewRows = previewsByRoot.getOrDefault(rec.getComment().getId(), List.of());
                    vo.setRepliesPreview(buildPreviewPage(previewRows, actor, scene, ranking, rec.getComment().getId(), admin, canSubmit));
                }
                items.add(vo);
            }

            boolean hasBefore = isBefore ? hasMoreInDir : (finalCursor != null && !slice.isEmpty());
            boolean hasAfter = isBefore ? (finalCursor != null && !slice.isEmpty()) : hasMoreInDir;

            CommentPageVO page = new CommentPageVO();
            page.setScene(scene);
            if (rootId == 0L && !admin) {
                page.setSummary(new CommentPageSummaryVO(
                        snapshot.publicCommentCount(),
                        snapshot.publicRootCount(),
                        canSubmit
                ));
            }
            page.setRankingContext(cursorSigner.encodeRanking(ranking));
            page.setItems(items);
            page.setHasBefore(hasBefore);
            page.setHasAfter(hasAfter);

            // 按 3 MiB 分页响应预算裁剪尾部条目，并基于最终保留首尾锚点签发双向游标
            int kept = boundPageItems(page, slice, ranking, endpoint, rootId, isBefore);
            List<CommentRecordProjection> keptSlice = slice.subList(0, kept);
            applyPageCursors(page, keptSlice, ranking, endpoint, rootId);

            Long pinnedId = snapshot.pinId() > 0L ? snapshot.pinId() : null;
            return new CommentPageResult(page, pinnedId, snapshot.publicCommentCount(), snapshot.publicRootCount());
        });
    }

    private DiscoverCommentLocateVO locateDiscover(
            CommentActor actor,
            String scene,
            long postId,
            long targetId,
            int audience,
            CommentSettingsSnapshot settings,
            Instant now
    ) {
        return txManager.executeRead(() -> {
            DiscoverCommentLocateVO res = new DiscoverCommentLocateVO();
            res.setScene(scene);
            res.setTargetCommentId(targetId);

            CommentPostCheckProjection post = postStateMapper.selectPostCheck(postId, audience, false);
            if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                res.setTargetStatus(CommentConstants.TARGET_POST_UNAVAILABLE);
                return res;
            }
            CommentEntity target = commentMapper.selectByScenePostAndId(scene, postId, targetId);
            if (target == null) {
                res.setTargetStatus(CommentConstants.TARGET_UNAVAILABLE);
                return res;
            }
            if (target.getDeleted() != null && target.getDeleted() != 0) {
                res.setTargetStatus(CommentConstants.TARGET_DELETED);
                return res;
            }
            if (target.getStatus() == null || target.getStatus() != CommentConstants.STATUS_PUBLISHED) {
                res.setTargetStatus(CommentConstants.TARGET_UNAVAILABLE);
                return res;
            }

            long rootId = (target.getRootId() != null && target.getRootId() > 0L) ? target.getRootId() : target.getId();
            boolean isReply = target.getLevel() != null && target.getLevel() > 0 && rootId != target.getId();
            List<Long> lookupIds = isReply ? List.of(rootId, targetId) : List.of(targetId);

            PostSnapshot snapshot = loadPostSnapshot(scene, postId, false);
            boolean canSubmit = settings.submitEnabled() && isSceneEnabledInDb(scene);
            CommentScope scope = new CommentScope(actor.getId(), actor.getSpaceId(), scene, postId, "public");
            CommentRanking ranking = buildRanking(scope, snapshot, now, settings.cursorTtl());

            List<CommentRecordProjection> records = commentMapper.selectRecordsByIds(
                    scene, postId, actor.getId(), ranking.cutoffId(), lookupIds, false);
            Map<Long, CommentRecordProjection> byId = new HashMap<>();
            if (records != null) {
                for (CommentRecordProjection rec : records) {
                    byId.put(rec.getComment().getId(), rec);
                }
            }
            CommentRecordProjection rootRec = byId.get(rootId);
            CommentRecordProjection targetRec = byId.get(targetId);
            if (rootRec == null || targetRec == null) {
                res.setTargetStatus(CommentConstants.TARGET_UNAVAILABLE);
                return res;
            }

            res.setTargetStatus(CommentConstants.TARGET_AVAILABLE);
            res.setRootCommentId(rootId);
            res.setRankingContext(cursorSigner.encodeRanking(ranking));
            res.setPathIds(isReply ? List.of(rootId, targetId) : List.of(targetId));

            CommentPageVO rootWindow = buildLocateSegment(
                    actor, scene, postId, 0L, rootRec, ranking, "roots", canSubmit);
            List<CommentSegmentVO> segments = new ArrayList<>();
            segments.add(CommentSegmentVO.from(0L, rootId, rootWindow));

            if (isReply) {
                CommentPageVO replyWindow = buildLocateSegment(
                        actor, scene, postId, rootId, targetRec, ranking, "replies", canSubmit);
                segments.add(CommentSegmentVO.from(rootId, targetId, replyWindow));
                long parentId = target.getParentId() != null ? target.getParentId() : rootId;
                res.setReplyTo(CommentAuthorPresenter.presentReplyTo(
                        parentId,
                        targetRec.getParentAuthorId(),
                        targetRec.getParentAuthorName(),
                        targetRec.isParentAnonymous(),
                        targetRec.getParentAnonymousNo(),
                        actor.getId(),
                        false
                ));
            }
            res.setSegments(segments);
            return res;
        });
    }

    private FeaturedCommentLocateVO locateFeatured(
            CommentActor actor,
            long postId,
            long targetId,
            int audience,
            CommentSettingsSnapshot settings,
            Instant now
    ) {
        return txManager.executeRead(() -> {
            FeaturedCommentLocateVO res = new FeaturedCommentLocateVO();
            CommentPostCheckProjection post = postStateMapper.selectPostCheck(postId, audience, true);
            if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                res.setTargetStatus(CommentConstants.TARGET_POST_UNAVAILABLE);
                return res;
            }
            CommentEntity target = commentMapper.selectByScenePostAndId(CommentConstants.SCENE_FEATURED, postId, targetId);
            if (target == null) {
                res.setTargetStatus(CommentConstants.TARGET_UNAVAILABLE);
                return res;
            }
            if (target.getDeleted() != null && target.getDeleted() != 0) {
                res.setTargetStatus(CommentConstants.TARGET_DELETED);
                return res;
            }
            boolean isMine = target.getAuthorId() != null && target.getAuthorId() == actor.getId();
            int status = target.getStatus() != null ? target.getStatus() : 0;
            if (status == CommentConstants.STATUS_RISK_DELETED) {
                if (!isMine) {
                    res.setTargetStatus(CommentConstants.TARGET_UNAVAILABLE);
                    return res;
                }
                res.setTargetStatus(CommentConstants.TARGET_RISK_DELETED);
            } else if (status == CommentConstants.STATUS_PENDING_SELECTION || status == CommentConstants.STATUS_NOT_SELECTED) {
                if (!isMine) {
                    res.setTargetStatus(CommentConstants.TARGET_UNAVAILABLE);
                    return res;
                }
                res.setTargetStatus(CommentConstants.TARGET_ONLY_ME);
            } else if (status == CommentConstants.STATUS_PUBLISHED) {
                res.setTargetStatus(CommentConstants.TARGET_VISIBLE);
            } else {
                res.setTargetStatus(CommentConstants.TARGET_UNAVAILABLE);
                return res;
            }

            PostSnapshot snapshot = loadPostSnapshot(CommentConstants.SCENE_FEATURED, postId, true);
            boolean canSubmit = settings.submitEnabled() && isSceneEnabledInDb(CommentConstants.SCENE_FEATURED) && post.isCommentsEnabled();
            CommentScope scope = new CommentScope(actor.getId(), actor.getSpaceId(), CommentConstants.SCENE_FEATURED, postId, "public");
            CommentRanking ranking = buildRanking(scope, snapshot, now, settings.cursorTtl());

            List<CommentRecordProjection> records = commentMapper.selectRecordsByIds(
                    CommentConstants.SCENE_FEATURED, postId, actor.getId(), ranking.cutoffId(), List.of(targetId), true);
            if (records == null || records.isEmpty()) {
                res.setTargetStatus(CommentConstants.TARGET_UNAVAILABLE);
                return res;
            }
            CommentRecordProjection targetRec = records.getFirst();
            targetRec.setTier(computeTier(targetRec.getComment().getId(), 0L, ranking));
            CommentSortKey anchor = toSortKey(targetRec);

            List<CommentRecordProjection> beforeRows = queryCursorPage(
                    CommentConstants.SCENE_FEATURED, postId, 0L, actor.getId(), ranking, LOCATE_NEIGHBOR_LIMIT, anchor, "before");
            Collections.reverse(beforeRows);
            List<CommentRecordProjection> afterRows = queryCursorPage(
                    CommentConstants.SCENE_FEATURED, postId, 0L, actor.getId(), ranking, LOCATE_NEIGHBOR_LIMIT, anchor, "after");

            res.setTarget(toCommentViewVO(targetRec, actor, CommentConstants.SCENE_FEATURED, ranking, false, canSubmit, false));
            List<CommentViewVO> beforeViews = new ArrayList<>(beforeRows.size());
            for (CommentRecordProjection r : beforeRows) {
                beforeViews.add(toCommentViewVO(r, actor, CommentConstants.SCENE_FEATURED, ranking, false, canSubmit, false));
            }
            List<CommentViewVO> afterViews = new ArrayList<>(afterRows.size());
            for (CommentRecordProjection r : afterRows) {
                afterViews.add(toCommentViewVO(r, actor, CommentConstants.SCENE_FEATURED, ranking, false, canSubmit, false));
            }
            res.setBefore(beforeViews);
            res.setAfter(afterViews);
            return res;
        });
    }

    private CommentPageVO buildLocateSegment(
            CommentActor actor,
            String scene,
            long postId,
            long rootId,
            CommentRecordProjection focusRec,
            CommentRanking ranking,
            String endpoint,
            boolean canSubmit
    ) {
        focusRec.setTier(computeTier(focusRec.getComment().getId(), rootId, ranking));
        CommentSortKey anchor = toSortKey(focusRec);

        List<CommentRecordProjection> beforeFetched = queryCursorPage(
                scene, postId, rootId, actor.getId(), ranking, LOCATE_NEIGHBOR_LIMIT + 1, anchor, "before");
        boolean hasBefore = beforeFetched.size() > LOCATE_NEIGHBOR_LIMIT;
        List<CommentRecordProjection> before = hasBefore
                ? new ArrayList<>(beforeFetched.subList(0, LOCATE_NEIGHBOR_LIMIT))
                : new ArrayList<>(beforeFetched);
        Collections.reverse(before);

        List<CommentRecordProjection> afterFetched = queryCursorPage(
                scene, postId, rootId, actor.getId(), ranking, LOCATE_NEIGHBOR_LIMIT + 1, anchor, "after");
        boolean hasAfter = afterFetched.size() > LOCATE_NEIGHBOR_LIMIT;
        List<CommentRecordProjection> after = hasAfter
                ? new ArrayList<>(afterFetched.subList(0, LOCATE_NEIGHBOR_LIMIT))
                : new ArrayList<>(afterFetched);

        List<CommentRecordProjection> combined = new ArrayList<>(before.size() + 1 + after.size());
        combined.addAll(before);
        combined.add(focusRec);
        combined.addAll(after);

        List<CommentViewVO> items = new ArrayList<>(combined.size());
        for (CommentRecordProjection rec : combined) {
            items.add(toCommentViewVO(rec, actor, scene, ranking, false, canSubmit, false));
        }

        CommentPageVO page = new CommentPageVO();
        page.setScene(scene);
        page.setItems(items);
        page.setHasBefore(hasBefore);
        page.setHasAfter(hasAfter);
        applyPageCursors(page, combined, ranking, endpoint, rootId);
        return page;
    }

    private CommentPostCheckProjection requireAvailablePost(long postId, int audience, boolean featured, boolean admin) {
        CommentPostCheckProjection post = postStateMapper.selectPostCheck(postId, audience, featured);
        if (post == null || post.isDeleted() || post.getStatus() != 1 || (!admin && !post.isVisible())) {
            throw CommentErrorCode.POST_UNAVAILABLE.toException();
        }
        return post;
    }

    private boolean isSceneEnabledInDb(String scene) {
        CommentSceneSettingEntity setting = sceneSettingMapper.selectActiveByScene(scene);
        return setting == null || Boolean.TRUE.equals(setting.getEnabled());
    }

    private PostSnapshot loadPostSnapshot(String scene, long postId, boolean featured) {
        if (!featured && commentMapper.countInconsistentExt(scene, postId) > 0L) {
            throw CommentErrorCode.INTERNAL_ERROR.toException();
        }
        CommentPostStateEntity state = postStateMapper.selectActiveBySceneAndPostId(scene, postId);
        long pinId = (state != null && state.getPinnedCommentId() != null) ? state.getPinnedCommentId() : 0L;
        long publicCommentCount = (state != null && state.getPublicCommentCount() != null) ? state.getPublicCommentCount() : 0L;
        long publicRootCount = (state != null && state.getPublicRootCount() != null) ? state.getPublicRootCount() : 0L;

        CommentSnapshotKeyProjection keys = commentMapper.selectSnapshotKeys(scene, postId);
        long cutoffId = keys != null ? keys.getCutoffId() : 0L;
        long pinRootId = keys != null ? keys.getPinRootId() : 0L;

        long hotId = 0L;
        long hotRootId = 0L;
        if (!featured) {
            CommentHotRowProjection hot = commentMapper.selectHotComment(scene, postId);
            if (hot != null && hot.getId() > 0L && hot.getId() != pinId) {
                hotId = hot.getId();
                hotRootId = hot.getRootId() > 0L ? hot.getRootId() : hot.getId();
            }
        }
        return new PostSnapshot(cutoffId, pinId, pinRootId, hotId, hotRootId, publicCommentCount, publicRootCount);
    }

    private List<CommentRecordProjection> queryCursorPage(
            String scene,
            long postId,
            long rootId,
            long actorId,
            CommentRanking ranking,
            int limit,
            CommentSortKey anchor,
            String direction
    ) {
        CommentCursorQueryParam param = new CommentCursorQueryParam();
        param.setScene(scene);
        param.setPostId(postId);
        param.setRootId(rootId);
        param.setActorId(actorId);
        param.setCutoffId(ranking.cutoffId());
        param.setPinId(ranking.pinId());
        param.setPinRootId(ranking.pinRootId());
        param.setHotId(ranking.hotId());
        param.setHotRootId(ranking.hotRootId());
        param.setLimit(limit);
        param.setAnchor(anchor);
        param.setDirection(direction);
        List<CommentRecordProjection> rows = commentMapper.selectCursorPage(param);
        return rows != null ? new ArrayList<>(rows) : new ArrayList<>();
    }

    private Map<Long, List<CommentRecordProjection>> loadReplyPreviews(
            String scene,
            long postId,
            long actorId,
            CommentRanking ranking,
            List<CommentRecordProjection> roots
    ) {
        List<Long> rootIds = new ArrayList<>(roots.size());
        for (CommentRecordProjection rec : roots) {
            if (rec.getComment() != null && rec.getComment().getId() != null) {
                rootIds.add(rec.getComment().getId());
            }
        }
        if (rootIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<CommentRecordProjection> rows = commentMapper.selectReplyPreviews(
                scene, postId, actorId, ranking.pinId(), ranking.hotId(), ranking.cutoffId(), rootIds);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, List<CommentRecordProjection>> grouped = new LinkedHashMap<>();
        for (CommentRecordProjection row : rows) {
            long rootId = row.getComment().getRootId() != null ? row.getComment().getRootId() : 0L;
            grouped.computeIfAbsent(rootId, k -> new ArrayList<>()).add(row);
        }
        return grouped;
    }

    private CommentPageVO buildPreviewPage(
            List<CommentRecordProjection> previewRows,
            CommentActor actor,
            String scene,
            CommentRanking ranking,
            long rootId,
            boolean admin,
            boolean canSubmit
    ) {
        boolean hasAfter = previewRows.size() > REPLY_PREVIEW_LIMIT;
        List<CommentRecordProjection> kept = hasAfter
                ? previewRows.subList(0, REPLY_PREVIEW_LIMIT)
                : previewRows;
        List<CommentViewVO> items = new ArrayList<>(kept.size());
        for (CommentRecordProjection rec : kept) {
            items.add(toCommentViewVO(rec, actor, scene, ranking, admin, canSubmit, true));
        }
        CommentPageVO preview = new CommentPageVO();
        preview.setScene(scene);
        preview.setItems(items);
        preview.setHasBefore(false);
        preview.setHasAfter(hasAfter);
        applyPageCursors(preview, kept, ranking, "replies", rootId);
        return preview;
    }

    private CommentViewVO toCommentViewVO(
            CommentRecordProjection rec,
            CommentActor actor,
            String scene,
            CommentRanking ranking,
            boolean admin,
            boolean canSubmit,
            boolean preview
    ) {
        CommentEntity c = rec.getComment();
        boolean featured = CommentScene.isFeatured(scene);
        long id = c.getId() != null ? c.getId() : 0L;
        long authorId = c.getAuthorId() != null ? c.getAuthorId() : 0L;
        boolean isMine = authorId == actor.getId();
        boolean isAnon = Boolean.TRUE.equals(c.getAnonymous());
        int statusCode = c.getStatus() != null ? c.getStatus() : 0;

        CommentViewVO vo = new CommentViewVO();
        vo.setId(id);
        vo.setPostId(c.getPostId() != null ? c.getPostId() : 0L);
        vo.setParentId(c.getParentId() != null ? c.getParentId() : 0L);
        vo.setRootId(c.getRootId() != null ? c.getRootId() : id);
        vo.setLevel(c.getLevel() != null ? c.getLevel() : 0);
        vo.setScene(scene);
        vo.setMine(isMine);
        vo.setAnonymous(isAnon);
        if (!featured && isAnon && c.getAnonymousNo() != null && c.getAnonymousNo() > 0L) {
            vo.setAnonymousNo(Long.toString(c.getAnonymousNo()));
        }

        if (featured) {
            vo.setAuthor(CommentAuthorPresenter.presentFeaturedCommentAuthor(c, actor.getId()));
            vo.setContent(statusCode == CommentConstants.STATUS_RISK_DELETED
                    ? CommentConstants.RISK_DELETED_SELF_CONTENT
                    : (c.getContent() != null ? c.getContent() : ""));
            vo.setStatus(CommentStatus.featuredNameOf(statusCode));
            vo.setVisibility(statusCode == CommentConstants.STATUS_PUBLISHED ? "public" : "onlyMe");
            vo.setCanLike(statusCode == CommentConstants.STATUS_PUBLISHED);
            vo.setCanReply(false);
            vo.setCanPin(false);
            vo.setCanDelete(isMine && statusCode != CommentConstants.STATUS_RISK_DELETED);
        } else {
            vo.setAuthor(admin
                    ? CommentAuthorPresenter.presentRealAuthor(
                            authorId,
                            c.getAuthorName(),
                            c.getAuthorSpaceId() != null ? c.getAuthorSpaceId() : 0L,
                            c.getAuthorSpaceName(),
                            isMine)
                    : CommentAuthorPresenter.presentDiscoverCommentAuthor(c, actor.getId()));
            vo.setContent(c.getContent() != null ? c.getContent() : "");
            vo.setStatus("published");
            vo.setVisibility("public");
            vo.setCanLike(true);
            vo.setCanReply(canSubmit);
            vo.setCanPin(actor.isCanPin());
            vo.setCanDelete(isMine);
        }

        vo.setCreatedAt(c.getCreatedAt() != null ? c.getCreatedAt().toInstant(ZoneOffset.UTC).getEpochSecond() : 0L);
        vo.setPublishedAt(c.getPublishedAt() != null ? c.getPublishedAt() : 0L);
        vo.setLikeCount(rec.getLikeCount());
        vo.setLikedByMe(rec.isLikedByMe());
        vo.setDirectReplyCount(rec.getDirectReplyCount());
        vo.setReplyCount(rec.getReplyCount());
        vo.setPinned(!featured && id > 0L && id == ranking.pinId());
        vo.setHot(!featured && id > 0L && id == ranking.hotId());
        vo.setFeatured(Boolean.TRUE.equals(c.getFeatured()));

        if (!featured && c.getLevel() != null && c.getLevel() > 0 && c.getParentId() != null && c.getParentId() > 0L) {
            vo.setReplyTo(CommentAuthorPresenter.presentReplyTo(
                    c.getParentId(),
                    rec.getParentAuthorId(),
                    rec.getParentAuthorName(),
                    rec.isParentAnonymous(),
                    rec.getParentAnonymousNo(),
                    actor.getId(),
                    admin
            ));
        }
        return vo;
    }

    private int boundPageItems(
            CommentPageVO page,
            List<CommentRecordProjection> slice,
            CommentRanking ranking,
            String endpoint,
            long rootId,
            boolean isBefore
    ) {
        if (slice.isEmpty()) {
            return 0;
        }
        int budget = CommentConstants.PAGE_RESPONSE_BUDGET - CommentConstants.PAGE_CURSOR_RESERVE;
        int currentSize = slice.size();
        while (currentSize > 1) {
            int encodedBytes = estimateJsonBytes(page);
            if (encodedBytes <= budget) {
                return currentSize;
            }
            currentSize--;
            page.setItems(new ArrayList<>(page.getItems().subList(0, currentSize)));
            if (isBefore) {
                page.setHasBefore(true);
            } else {
                page.setHasAfter(true);
            }
        }
        return currentSize;
    }

    private int estimateJsonBytes(Object value) {
        try {
            return objectMapper.writeValueAsBytes(value).length;
        } catch (Exception ex) {
            return 0;
        }
    }

    private void applyPageCursors(
            CommentPageVO page,
            List<CommentRecordProjection> records,
            CommentRanking ranking,
            String endpoint,
            long rootId
    ) {
        if (records == null || records.isEmpty()) {
            page.setBeforeCursor(null);
            page.setAfterCursor(null);
            return;
        }
        if (page.isHasBefore()) {
            CommentCursorPayload beforePayload = new CommentCursorPayload(
                    ranking, endpoint, rootId, "before", CommentConstants.CURSOR_ORDER_V1, toSortKey(records.getFirst()));
            page.setBeforeCursor(cursorSigner.encodeCursor(beforePayload));
        } else {
            page.setBeforeCursor(null);
        }
        if (page.isHasAfter()) {
            CommentCursorPayload afterPayload = new CommentCursorPayload(
                    ranking, endpoint, rootId, "after", CommentConstants.CURSOR_ORDER_V1, toSortKey(records.getLast()));
            page.setAfterCursor(cursorSigner.encodeCursor(afterPayload));
        } else {
            page.setAfterCursor(null);
        }
    }

    private void enrichFeaturedAvatarUrls(List<CommentViewVO> items) {
        if (storageClient == null || items == null || items.isEmpty()) {
            return;
        }
        for (CommentViewVO item : items) {
            enrichFeaturedSingleAvatar(item);
        }
    }

    private void enrichFeaturedLocateAvatars(FeaturedCommentLocateVO locate) {
        if (storageClient == null || locate == null) {
            return;
        }
        enrichFeaturedAvatarUrls(locate.getBefore());
        enrichFeaturedSingleAvatar(locate.getTarget());
        enrichFeaturedAvatarUrls(locate.getAfter());
    }

    private void enrichFeaturedSingleAvatar(CommentViewVO item) {
        if (item == null || !item.isAnonymous()) {
            return;
        }
        CommentAuthorVO author = item.getAuthor();
        if (author instanceof FeaturedAuthorVO featuredAuthor) {
            String raw = featuredAuthor.getAvatarUrl();
            if (raw != null && !raw.isBlank() && !isAbsoluteUrl(raw)) {
                featuredAuthor.setAvatarUrl(storageClient.publicUrl(raw));
            }
        }
    }

    private static boolean isAbsoluteUrl(String url) {
        return url.startsWith("http://") || url.startsWith("https://") || url.startsWith("/");
    }

    private static CommentRanking buildRanking(
            CommentScope scope,
            PostSnapshot snapshot,
            Instant now,
            java.time.Duration ttl
    ) {
        long issued = now.getEpochSecond();
        long expires = now.plus(ttl).getEpochSecond();
        return new CommentRanking(
                scope.actorId(),
                scope.spaceId(),
                scope.scene(),
                scope.postId(),
                scope.purpose(),
                snapshot.cutoffId(),
                snapshot.pinId(),
                snapshot.pinRootId(),
                snapshot.hotId(),
                snapshot.hotRootId(),
                issued,
                expires
        );
    }

    private static int computeTier(long commentId, long rootId, CommentRanking ranking) {
        long firstTarget = rootId == 0L
                ? (ranking.pinRootId() > 0L ? ranking.pinRootId() : ranking.pinId())
                : ranking.pinId();
        long hotTarget = rootId == 0L ? ranking.hotRootId() : ranking.hotId();
        if (firstTarget > 0L && commentId == firstTarget) {
            return 0;
        }
        if (hotTarget > 0L && commentId == hotTarget) {
            return 1;
        }
        return 2;
    }

    private static CommentSortKey toSortKey(CommentRecordProjection rec) {
        CommentEntity c = rec.getComment();
        long publishedAt = c.getPublishedAt() != null ? c.getPublishedAt() : 0L;
        long id = c.getId() != null ? c.getId() : 0L;
        return new CommentSortKey(rec.getTier(), rec.getLikeCount(), publishedAt, id);
    }

    private record PostSnapshot(
            long cutoffId,
            long pinId,
            long pinRootId,
            long hotId,
            long hotRootId,
            long publicCommentCount,
            long publicRootCount
    ) {
    }

    private record CommentPageResult(
            CommentPageVO page,
            Long pinnedCommentId,
            long publicCommentCount,
            long publicRootCount
    ) {
    }
}
