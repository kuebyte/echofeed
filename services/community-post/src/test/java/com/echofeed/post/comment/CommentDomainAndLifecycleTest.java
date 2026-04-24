package com.echofeed.post.comment;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.converter.CommentConverter;
import com.echofeed.post.comment.dto.AdminCommentActionReqDTO;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.dto.CreateCommentReqDTO;
import com.echofeed.post.comment.dto.DeleteCommentReqDTO;
import com.echofeed.post.comment.dto.LikeCommentReqDTO;
import com.echofeed.post.comment.entity.CommentAdminLogEntity;
import com.echofeed.post.comment.entity.CommentAuditRecordEntity;
import com.echofeed.post.comment.entity.CommentEntity;
import com.echofeed.post.comment.entity.CommentExtEntity;
import com.echofeed.post.comment.entity.CommentPostStateEntity;
import com.echofeed.post.comment.entity.CommentSceneSettingEntity;
import com.echofeed.post.comment.entity.projection.AdminCommentProjection;
import com.echofeed.post.comment.entity.projection.CommentCursorQueryParam;
import com.echofeed.post.comment.entity.projection.CommentDeleteCountsProjection;
import com.echofeed.post.comment.entity.projection.CommentPostCheckProjection;
import com.echofeed.post.comment.entity.projection.CommentRecordProjection;
import com.echofeed.post.comment.entity.projection.CommentSnapshotKeyProjection;
import com.echofeed.post.comment.entity.projection.InteractionReminderProjection;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.enums.CommentScene;
import com.echofeed.post.comment.manager.CommentAuditManager;
import com.echofeed.post.comment.manager.CommentIdentityManager;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.echofeed.post.comment.manager.CommentTrafficManager;
import com.echofeed.post.comment.manager.CommentTransactionManager;
import com.echofeed.post.comment.manager.FeaturedAnonymousIdentityManager;
import com.echofeed.post.comment.mapper.CommentAdminLogMapper;
import com.echofeed.post.comment.mapper.CommentAuditRecordMapper;
import com.echofeed.post.comment.mapper.CommentExtMapper;
import com.echofeed.post.comment.mapper.CommentLikeMapper;
import com.echofeed.post.comment.mapper.CommentMapper;
import com.echofeed.post.comment.mapper.CommentOpportunityMapper;
import com.echofeed.post.comment.mapper.CommentPostStateMapper;
import com.echofeed.post.comment.mapper.CommentSceneSettingMapper;
import com.echofeed.post.comment.mapper.InteractionReminderMapper;
import com.echofeed.post.comment.service.AdminCommentService;
import com.echofeed.post.comment.service.CommentCommandService;
import com.echofeed.post.comment.service.CommentFeaturedHookImpl;
import com.echofeed.post.comment.service.CommentQueryService;
import com.echofeed.post.comment.service.CommentReminderService;
import com.echofeed.post.comment.util.CommentContentRules;
import com.echofeed.post.comment.util.CommentCursorSigner;
import com.echofeed.post.comment.vo.AdminCommentDetailVO;
import com.echofeed.post.comment.vo.CommentCreatedVO;
import com.echofeed.post.comment.vo.CommentDeletedVO;
import com.echofeed.post.comment.vo.CommentLikedVO;
import com.echofeed.post.comment.vo.CommentReminderPageVO;
import com.echofeed.post.comment.vo.DiscoverCommentCreatedVO;
import com.echofeed.post.comment.vo.DiscoverCommentLocateVO;
import com.echofeed.post.common.PostFeaturedHook;
import com.echofeed.post.common.ScoreReconcileHook;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.config.DynamicPostConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 评论核心服务链路单元测试（基于 9 个 MyBatis-Plus Mapper 与 4 个传统 Service）：
 * <ul>
 *     <li>发评幂等重放与 {@code requestHash} 冲突；</li>
 *     <li>精准定位所有 {@code targetStatus} 与双段窗口；</li>
 *     <li>互动提醒分页、未读统计、按 ID/全部已读；</li>
 *     <li>发评/删评触发 {@link ScoreReconcileHook} 及 {@link CommentFeaturedHookImpl} 对接 {@link CommentMapper}；</li>
 *     <li>管理端评论详情真实返回 {@code auditRecords} 与 {@code recentOperations}（每类最多 50 条）；</li>
 *     <li>精选管理动作 {@code commentId <= 0} 返回 400 {@code invalid_argument} 及精选点赞零多余 RPC。</li>
 * </ul>
 */
class CommentDomainAndLifecycleTest {

    private static final String CURSOR_KEY = "unit-test-comment-cursor-key-32bytes!!";
    private static final String REQ_UUID = "550e8400-e29b-41d4-a716-446655440000";

    private CommentMapper commentMapper;
    private CommentExtMapper commentExtMapper;
    private CommentLikeMapper commentLikeMapper;
    private CommentPostStateMapper postStateMapper;
    private CommentOpportunityMapper opportunityMapper;
    private CommentAuditRecordMapper auditRecordMapper;
    private InteractionReminderMapper reminderMapper;
    private CommentAdminLogMapper adminLogMapper;
    private CommentSceneSettingMapper sceneSettingMapper;
    private CommentAuditManager auditManager;
    private CommentTrafficManager trafficManager;
    private CommentIdentityManager identityManager;
    private ScoreReconcileHook scoreHook;

    private CommentCommandService commandService;
    private CommentQueryService queryService;
    private CommentReminderService reminderService;
    private AdminCommentService adminCommentService;
    private CommentActor actor;
    private CommentActor adminActor;

    @BeforeEach
    void setUp() {
        commentMapper = mock(CommentMapper.class);
        commentExtMapper = mock(CommentExtMapper.class);
        commentLikeMapper = mock(CommentLikeMapper.class);
        postStateMapper = mock(CommentPostStateMapper.class);
        opportunityMapper = mock(CommentOpportunityMapper.class);
        auditRecordMapper = mock(CommentAuditRecordMapper.class);
        reminderMapper = mock(InteractionReminderMapper.class);
        adminLogMapper = mock(CommentAdminLogMapper.class);
        sceneSettingMapper = mock(CommentSceneSettingMapper.class);
        auditManager = mock(CommentAuditManager.class);
        trafficManager = mock(CommentTrafficManager.class);
        identityManager = mock(CommentIdentityManager.class);
        scoreHook = mock(ScoreReconcileHook.class);

        CommunityPostProperties props = new CommunityPostProperties();
        DynamicPostConfigService dynamicConfig = new DynamicPostConfigService(props);
        FeaturedAnonymousIdentityManager anonManager = new FeaturedAnonymousIdentityManager(props, dynamicConfig);
        CommentSettingsManager settingsManager = new CommentSettingsManager(props, dynamicConfig, anonManager);
        CommentCursorSigner signer = CommentCursorSigner.create("v1", Map.of("v1", CURSOR_KEY));
        CommentTransactionManager txManager = CommentTransactionManager.noOp();
        ObjectMapper objectMapper = new ObjectMapper();

        commandService = new CommentCommandService(
                commentMapper, commentExtMapper, commentLikeMapper, postStateMapper, opportunityMapper,
                auditRecordMapper, reminderMapper, sceneSettingMapper, auditManager, trafficManager,
                identityManager, anonManager, settingsManager, txManager, scoreHook
        );
        queryService = new CommentQueryService(
                commentMapper, postStateMapper, opportunityMapper, sceneSettingMapper,
                signer, settingsManager, txManager, CommentConverter.INSTANCE,
                (io.github.kuebyte.base.storage.ObjectStorageClient) null, objectMapper
        );
        reminderService = new CommentReminderService(reminderMapper, signer, settingsManager, txManager);
        adminCommentService = new AdminCommentService(
                commentMapper, postStateMapper, auditRecordMapper, adminLogMapper, sceneSettingMapper,
                queryService, settingsManager, txManager, CommentConverter.INSTANCE, scoreHook, objectMapper
        );

        actor = new CommentActor(1001L, 100L, CommentConstants.ROLE_LEVEL_USER, "张三", "技术圈", "", false, false, false);
        adminActor = new CommentActor(9001L, 0L, CommentConstants.ROLE_LEVEL_CREATOR_OR_ADMIN, "ops", "", "", true, true, true);
    }

    @Test
    void shouldReplaySameHashAndRejectRequestHashConflict() {
        when(postStateMapper.selectPostCheck(500L, 1, false))
                .thenReturn(new CommentPostCheckProjection(500L, 1, false, true, true));

        CommentEntity stored = sampleComment(888L, 500L, null, 888L, 0, 1001L, "幂等测试内容", false, null);
        stored.setClientRequestId(REQ_UUID);
        stored.setRequestHash(CommentContentRules.anonymousRequestHash(500L, 0L, "幂等测试内容", false));
        when(commentMapper.selectByRequest(CommentConstants.SCENE_DISCOVER, 1001L, REQ_UUID)).thenReturn(stored);

        // 1. 同 key 同 hash 幂等重放成功
        CreateCommentReqDTO sameReq = new CreateCommentReqDTO();
        sameReq.setPostId(500L);
        sameReq.setParentId(0L);
        sameReq.setContent("  幂等测试内容  ");
        sameReq.setClientRequestId(REQ_UUID);
        sameReq.setAnonymous(false);

        CommentCreatedVO replayed = commandService.replayIfPresent(actor, CommentConstants.SCENE_DISCOVER, sameReq);
        assertNotNull(replayed);
        assertTrue(replayed instanceof DiscoverCommentCreatedVO);
        DiscoverCommentCreatedVO discoverReplayed = (DiscoverCommentCreatedVO) replayed;
        assertEquals(888L, discoverReplayed.getCommentId());
        assertNotNull(discoverReplayed.getComment());
        assertEquals("published", discoverReplayed.getStatus());

        // 2. 同 key 不同内容触发 idempotency_conflict (409)
        CreateCommentReqDTO conflictReq = new CreateCommentReqDTO();
        conflictReq.setPostId(500L);
        conflictReq.setParentId(0L);
        conflictReq.setContent("被篡改的另一段正文");
        conflictReq.setClientRequestId(REQ_UUID);
        conflictReq.setAnonymous(false);

        BusinessException conflict = assertThrows(BusinessException.class, () ->
                commandService.replayIfPresent(actor, CommentConstants.SCENE_DISCOVER, conflictReq));
        assertEquals(CommentConstants.REASON_IDEMPOTENCY_CONFLICT, conflict.getReason());
        assertEquals(409, CommentErrorCode.IDEMPOTENCY_CONFLICT.resolveFor(CommentOperationType.CREATE, null).code());
    }

    @Test
    void shouldLocateTargetWindowAndHandleAllTargetStatuses() {
        // 1. 帖子不可用 -> post_unavailable
        when(postStateMapper.selectPostCheck(999L, 1, false)).thenReturn(null);
        DiscoverCommentLocateVO postOff = (DiscoverCommentLocateVO) queryService.locateComment(
                actor, CommentConstants.SCENE_DISCOVER, 999L, 10L);
        assertEquals(CommentConstants.TARGET_POST_UNAVAILABLE, postOff.getTargetStatus());

        // 2. 评论已删除 -> deleted
        when(postStateMapper.selectPostCheck(500L, 1, false))
                .thenReturn(new CommentPostCheckProjection(500L, 1, false, true, true));
        CommentEntity deletedRow = sampleComment(701L, 500L, null, 701L, 0, 1002L, "已删", false, null);
        deletedRow.setDeleted(1);
        deletedRow.setStatus(CommentConstants.STATUS_USER_DELETED);
        when(commentMapper.selectByScenePostAndId(CommentConstants.SCENE_DISCOVER, 500L, 701L)).thenReturn(deletedRow);
        DiscoverCommentLocateVO deletedRes = (DiscoverCommentLocateVO) queryService.locateComment(
                actor, CommentConstants.SCENE_DISCOVER, 500L, 701L);
        assertEquals(CommentConstants.TARGET_DELETED, deletedRes.getTargetStatus());

        // 3. 评论不存在 -> unavailable
        when(commentMapper.selectByScenePostAndId(CommentConstants.SCENE_DISCOVER, 500L, 702L)).thenReturn(null);
        DiscoverCommentLocateVO missingRes = (DiscoverCommentLocateVO) queryService.locateComment(
                actor, CommentConstants.SCENE_DISCOVER, 500L, 702L);
        assertEquals(CommentConstants.TARGET_UNAVAILABLE, missingRes.getTargetStatus());

        // 4. 二级回复正常定位 -> available + 双段窗口（根评论窗口 + 回复窗口）
        CommentEntity rootRow = sampleComment(800L, 500L, null, 800L, 0, 1002L, "主评论", false, null);
        CommentEntity replyRow = sampleComment(801L, 500L, 800L, 800L, 1, 1003L, "楼中楼回复", false, null);
        CommentRecordProjection rootRec = toRecord(rootRow, 2, 5L);
        CommentRecordProjection replyRec = toRecord(replyRow, 2, 1L);
        replyRec.setParentAuthorId(1002L);
        replyRec.setParentAuthorName("主评论作者");
        CommentRecordProjection prevSibling = toRecord(
                sampleComment(799L, 500L, null, 799L, 0, 1004L, "前一条", false, null), 2, 6L);
        CommentRecordProjection nextSibling = toRecord(
                sampleComment(802L, 500L, null, 802L, 0, 1005L, "后一条", false, null), 2, 4L);

        when(commentMapper.selectByScenePostAndId(CommentConstants.SCENE_DISCOVER, 500L, 801L)).thenReturn(replyRow);
        when(commentMapper.countInconsistentExt(CommentConstants.SCENE_DISCOVER, 500L)).thenReturn(0L);
        CommentPostStateEntity state = new CommentPostStateEntity();
        state.setPublicCommentCount(10L);
        state.setPublicRootCount(5L);
        when(postStateMapper.selectActiveBySceneAndPostId(CommentConstants.SCENE_DISCOVER, 500L)).thenReturn(state);
        when(commentMapper.selectSnapshotKeys(CommentConstants.SCENE_DISCOVER, 500L))
                .thenReturn(new CommentSnapshotKeyProjection(900L, 0L));
        when(commentMapper.selectHotComment(CommentConstants.SCENE_DISCOVER, 500L)).thenReturn(null);
        CommentSceneSettingEntity setting = new CommentSceneSettingEntity();
        setting.setEnabled(true);
        when(sceneSettingMapper.selectActiveByScene(CommentConstants.SCENE_DISCOVER)).thenReturn(setting);
        when(commentMapper.selectRecordsByIds(CommentConstants.SCENE_DISCOVER, 500L, 1001L, 900L, List.of(800L, 801L), false))
                .thenReturn(List.of(rootRec, replyRec));
        when(commentMapper.selectCursorPage(any(CommentCursorQueryParam.class))).thenAnswer(inv -> {
            CommentCursorQueryParam q = inv.getArgument(0);
            if (q.getRootId() == 0L && "before".equals(q.getDirection())) {
                return List.of(prevSibling);
            }
            if (q.getRootId() == 0L && "after".equals(q.getDirection())) {
                return List.of(nextSibling);
            }
            return List.of();
        });

        DiscoverCommentLocateVO located = (DiscoverCommentLocateVO) queryService.locateComment(
                actor, CommentConstants.SCENE_DISCOVER, 500L, 801L);
        assertEquals(CommentConstants.TARGET_AVAILABLE, located.getTargetStatus());
        assertEquals(800L, located.getRootCommentId());
        assertEquals(List.of(800L, 801L), located.getPathIds());
        assertEquals(2, located.getSegments().size());
        assertEquals(3, located.getSegments().get(0).getItems().size());
        assertEquals(800L, located.getSegments().get(0).getFocusId());
        assertEquals(801L, located.getSegments().get(1).getFocusId());
        assertNotNull(located.getReplyTo());
    }

    @Test
    void shouldPaginateRemindersMarkReadAndNotifyScoreAndFeaturedHooks() {
        // 1. 构造 21 条互动提醒，验证截取 20 条并签发可解码的 nextCursor
        List<InteractionReminderProjection> rows = new ArrayList<>();
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        for (int i = 0; i < 21; i++) {
            InteractionReminderProjection r = new InteractionReminderProjection();
            r.setId(200L - i);
            r.setScene(CommentConstants.SCENE_DISCOVER);
            r.setType(i == 0 ? CommentConstants.REMINDER_TYPE_REPLY : CommentConstants.REMINDER_TYPE_LIKE);
            r.setRecipientId(1001L);
            r.setActorId(2000L + i);
            r.setPostId(500L);
            r.setSourceCommentId(900L + i);
            r.setRootCommentId(900L);
            r.setActorName("互动用户" + i);
            r.setActorAnonymous(i == 0);
            r.setActorAnonymousNo(i == 0 ? 5L : null);
            r.setCreatedAt(nowUtc);
            r.setTargetStatus(CommentConstants.TARGET_AVAILABLE);
            rows.add(r);
        }
        when(reminderMapper.selectReminderPage(CommentConstants.SCENE_DISCOVER, 1001L, 0L, 21, 1)).thenReturn(rows);
        when(reminderMapper.countUnread(CommentConstants.SCENE_DISCOVER, 1001L)).thenReturn(9L);

        CommentReminderPageVO page = reminderService.listReminders(actor, CommentConstants.SCENE_DISCOVER, "");
        assertEquals(9L, page.getUnreadCount());
        assertEquals(20, page.getItems().size());
        assertTrue(page.isHasMore());
        assertNotNull(page.getNextCursor());
        assertEquals("匿名用户5", page.getItems().getFirst().getActor().getDisplayName());

        // 2. 下一页游标能被准确解析并透传 beforeId = 181
        when(reminderMapper.selectReminderPage(CommentConstants.SCENE_DISCOVER, 1001L, 181L, 21, 1)).thenReturn(List.of());
        CommentReminderPageVO page2 = reminderService.listReminders(actor, CommentConstants.SCENE_DISCOVER, page.getNextCursor());
        assertFalse(page2.isHasMore());
        assertNull(page2.getNextCursor());

        // 3. 单批已读与全部已读
        when(reminderMapper.markReadByIds(eq(CommentConstants.SCENE_DISCOVER), eq(1001L), eq(List.of(200L, 199L)), anyLong(), any()))
                .thenReturn(2);
        assertEquals(2L, reminderService.markRemindersRead(actor, CommentConstants.SCENE_DISCOVER, List.of(200L, 199L)).changedCount());

        when(reminderMapper.markReadAll(eq(CommentConstants.SCENE_DISCOVER), eq(1001L), anyLong(), any())).thenReturn(7);
        assertEquals(7L, reminderService.markAllRemindersRead(actor, CommentConstants.SCENE_DISCOVER).changedCount());

        // 4. 发评/删评触发 ScoreReconcileHook
        CommentSceneSettingEntity setting = new CommentSceneSettingEntity();
        setting.setEnabled(true);
        setting.setNewAnonymousEnabled(true);
        when(sceneSettingMapper.lockBySceneForShare(CommentConstants.SCENE_DISCOVER)).thenReturn(setting);
        when(postStateMapper.lockPostForShare(500L, 1, false))
                .thenReturn(new CommentPostCheckProjection(500L, 1, false, true, true));
        CommentPostStateEntity postState = new CommentPostStateEntity();
        postState.setId(1L);
        postState.setLastAllocatedNo(0L);
        when(postStateMapper.lockStateForUpdate(CommentConstants.SCENE_DISCOVER, 500L)).thenReturn(postState);
        when(commentMapper.selectByRequest(CommentConstants.SCENE_DISCOVER, 1001L, REQ_UUID)).thenReturn(null);
        when(commentMapper.nextCommentId()).thenReturn(999L);
        when(commentMapper.insertIgnoreConflict(any())).thenReturn(1);

        CreateCommentReqDTO createReq = new CreateCommentReqDTO();
        createReq.setPostId(500L);
        createReq.setParentId(0L);
        createReq.setContent("新评论");
        createReq.setClientRequestId(REQ_UUID);
        commandService.publishComment(actor, CommentConstants.SCENE_DISCOVER, createReq, List.of());

        // 校验写入 tbl_community_comment_ext 时必填字段 postId 与 likeReachedAt 均非空
        ArgumentCaptor<CommentExtEntity> extCaptor = ArgumentCaptor.forClass(CommentExtEntity.class);
        verify(commentExtMapper).insert(extCaptor.capture());
        CommentExtEntity savedExt = extCaptor.getValue();
        assertEquals(CommentConstants.SCENE_DISCOVER, savedExt.getScene());
        assertEquals(999L, savedExt.getCommentId());
        assertEquals(500L, savedExt.getPostId());
        assertNotNull(savedExt.getLikeReachedAt());

        verify(scoreHook).onCommentPublished(eq(999L), eq(500L), eq(1001L), eq(100L), any(OffsetDateTime.class));

        CommentEntity toDelete = sampleComment(999L, 500L, null, 999L, 0, 1001L, "新评论", false, null);
        when(commentMapper.selectBySceneAndId(CommentConstants.SCENE_DISCOVER, 999L)).thenReturn(toDelete);
        when(commentMapper.lockBySceneAndIdForUpdate(CommentConstants.SCENE_DISCOVER, 999L)).thenReturn(toDelete);
        when(commentMapper.cascadeDeleteDiscoverSubtree(
                eq(CommentConstants.SCENE_DISCOVER), eq(500L), eq(999L), anyLong(), eq(1001L), any()))
                .thenReturn(new CommentDeleteCountsProjection(1L, 1L, 0L, 0L, 1L));
        DeleteCommentReqDTO deleteReq = new DeleteCommentReqDTO();
        deleteReq.setCommentId(999L);
        CommentDeletedVO deletedVO = commandService.deleteComment(actor, CommentConstants.SCENE_DISCOVER, deleteReq);
        assertEquals(1L, deletedVO.getRemovedPublicCount());
        verify(scoreHook).onCommentRemoved(eq(999L), any(OffsetDateTime.class));

        // 5. CommentFeaturedHookImpl 注入 CommentMapper 执行摘要查询与精选状态回调
        when(commentMapper.selectById(999L)).thenReturn(toDelete);
        CommentFeaturedHookImpl featuredHook = new CommentFeaturedHookImpl(commentMapper);
        PostFeaturedHook.ContentSummary summary = featuredHook.findCommentSummary(999L);
        assertNotNull(summary);
        assertEquals(999L, summary.contentId());
        assertEquals("comment", summary.contentType());
        assertTrue(summary.active());

        OffsetDateTime featuredAt = OffsetDateTime.of(2026, 6, 15, 10, 0, 0, 0, ZoneOffset.UTC);
        featuredHook.onCommentFeaturedChanged(999L, true, featuredAt);
        verify(commentMapper).updateFeaturedStatus(eq(999L), eq(true), eq(featuredAt), eq(LocalDate.of(2026, 6, 1)));
    }

    @Test
    void shouldPopulateAdminDetailAuditAndOperationsAndFixFeaturedValidationAndLikeRpcBug() {
        // 1. 决策点 3 / BUG-17 修复：管理端详情真实查询并填充 auditRecords 与 recentOperations（各最多 50 条）
        CommentEntity detailComment = sampleComment(800L, 500L, null, 800L, 0, 1001L, "详情正文", false, null);
        AdminCommentProjection detailProj = new AdminCommentProjection();
        detailProj.setComment(detailComment);
        detailProj.setPostTitle("测试文章");
        detailProj.setLikeCount(12L);
        detailProj.setPostOperable(true);
        when(commentMapper.selectAdminCommentDetail(CommentConstants.SCENE_DISCOVER, 800L, 1)).thenReturn(detailProj);

        CommentAuditRecordEntity auditRec = new CommentAuditRecordEntity();
        auditRec.setProvider("local");
        auditRec.setResult("pass");
        auditRec.setReasonCode("");
        auditRec.setPolicyVersion("v1");
        auditRec.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        when(auditRecordMapper.selectRecentByCommentId(CommentConstants.SCENE_DISCOVER, 800L, 50))
                .thenReturn(List.of(auditRec));

        CommentAdminLogEntity opLog = new CommentAdminLogEntity();
        opLog.setId(501L);
        opLog.setAction("pin");
        opLog.setOperatorId(9001L);
        opLog.setOperatorName("ops");
        opLog.setOldPinnedId(0L);
        opLog.setNewPinnedId(800L);
        opLog.setBeforeState("{\"pinnedCommentId\":0}");
        opLog.setAfterState("{\"pinnedCommentId\":800}");
        opLog.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        when(adminLogMapper.selectOperationsByComment(CommentConstants.SCENE_DISCOVER, 800L, 50, 0))
                .thenReturn(List.of(opLog));

        AdminCommentDetailVO detail = adminCommentService.getCommentDetail(adminActor, CommentScene.DISCOVER, 800L);
        assertEquals(800L, detail.getId());
        assertEquals(1, detail.getAuditRecords().size());
        assertEquals("local", detail.getAuditRecords().getFirst().getProvider());
        assertEquals("pass", detail.getAuditRecords().getFirst().getResult());
        assertEquals(1, detail.getRecentOperations().size());
        assertEquals(501L, detail.getRecentOperations().getFirst().getId());
        assertEquals("pin", detail.getRecentOperations().getFirst().getAction());
        assertEquals(800, detail.getRecentOperations().getFirst().getAfterState().get("pinnedCommentId"));

        // 2. BUG-17 修复：精选管理动作 commentId <= 0 必须返回 400 invalid_argument，而非 403 permission_denied
        AdminCommentActionReqDTO badActionReq = new AdminCommentActionReqDTO();
        badActionReq.setCommentId(0L);
        badActionReq.setAction("select");
        badActionReq.setClientRequestId(REQ_UUID);
        CommentActor noPinAdmin = new CommentActor(9002L, 0L, 2, "viewer", "", "", true, false, false);
        BusinessException badIdEx = assertThrows(BusinessException.class, () ->
                adminCommentService.executeCommentAction(noPinAdmin, CommentScene.FEATURED, badActionReq));
        assertEquals(CommentConstants.REASON_INVALID_ARGUMENT, badIdEx.getReason());
        assertEquals(400, badIdEx.getCode());

        // 3. BUG-17 修复：精选场景点赞绝不浪费调用 account-service resolveProfile RPC
        CommentEntity featuredComment = sampleComment(900L, 500L, null, 900L, 0, 2002L, "精选好评", false, null);
        featuredComment.setScene(CommentConstants.SCENE_FEATURED);
        when(commentMapper.selectForLike(CommentConstants.SCENE_FEATURED, 900L, 1001L, true)).thenReturn(featuredComment);
        when(postStateMapper.lockPostForShare(500L, 2, true))
                .thenReturn(new CommentPostCheckProjection(500L, 1, false, true, true));
        when(commentMapper.lockBySceneAndIdForUpdate(CommentConstants.SCENE_FEATURED, 900L)).thenReturn(featuredComment);
        when(commentLikeMapper.selectDeletedFlag(CommentConstants.SCENE_FEATURED, 900L, 1001L)).thenReturn(null);
        when(commentExtMapper.updateLikeCountDelta(eq(CommentConstants.SCENE_FEATURED), eq(900L), eq(1L), any())).thenReturn(1);
        when(commentExtMapper.selectLikeCount(CommentConstants.SCENE_FEATURED, 900L)).thenReturn(1L);

        LikeCommentReqDTO likeReq = new LikeCommentReqDTO();
        likeReq.setCommentId(900L);
        likeReq.setAction("like");
        CommentLikedVO likedVO = commandService.likeComment(actor, CommentConstants.SCENE_FEATURED, likeReq);
        assertTrue(likedVO.isLikedByMe());
        assertEquals(1L, likedVO.getLikeCount());
        verify(identityManager, never()).resolveProfile(any());
        verify(commentMapper, never()).needsLikeProfile(eq(CommentConstants.SCENE_FEATURED), anyLong(), anyLong());
    }

    private static CommentEntity sampleComment(
            long id,
            long postId,
            Long parentId,
            long rootId,
            int level,
            long authorId,
            String content,
            boolean anonymous,
            Long anonymousNo
    ) {
        Instant now = Instant.now();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        CommentEntity row = new CommentEntity();
        row.setId(id);
        row.setScene(CommentConstants.SCENE_DISCOVER);
        row.setPostId(postId);
        row.setParentId(parentId);
        row.setRootId(rootId);
        row.setLevel(level);
        row.setAuthorId(authorId);
        row.setAuthorSpaceId(100L);
        row.setAuthorName("测试用户");
        row.setAuthorSpaceName("技术圈");
        row.setContent(content);
        row.setAnonymous(anonymous);
        row.setAnonymousNo(anonymousNo);
        row.setStatus(CommentConstants.STATUS_PUBLISHED);
        row.setManageVersion(0L);
        row.setPublishedAt(now.getEpochSecond());
        row.setCreatedAt(nowUtc);
        row.setUpdatedAt(nowUtc);
        row.setDeleted(0);
        return row;
    }

    private static CommentRecordProjection toRecord(CommentEntity row, int tier, long likeCount) {
        CommentRecordProjection rec = new CommentRecordProjection();
        rec.setComment(row);
        rec.setTier(tier);
        rec.setExtId(row.getId());
        rec.setLikeCount(likeCount);
        return rec;
    }
}
