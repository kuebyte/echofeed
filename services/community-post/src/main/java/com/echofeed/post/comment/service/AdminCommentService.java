package com.echofeed.post.comment.service;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.converter.CommentConverter;
import com.echofeed.post.comment.dto.AdminCommentActionReqDTO;
import com.echofeed.post.comment.dto.AdminCommentOperationsReqDTO;
import com.echofeed.post.comment.dto.AdminManageListReqDTO;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.dto.CommentSettingsSnapshot;
import com.echofeed.post.comment.dto.PinCommentReqDTO;
import com.echofeed.post.comment.dto.UpdatePostCommentSettingReqDTO;
import com.echofeed.post.comment.dto.UpdateSceneSettingReqDTO;
import com.echofeed.post.comment.entity.CommentAdminLogEntity;
import com.echofeed.post.comment.entity.CommentAuditRecordEntity;
import com.echofeed.post.comment.entity.CommentEntity;
import com.echofeed.post.comment.entity.CommentPostStateEntity;
import com.echofeed.post.comment.entity.CommentSceneSettingEntity;
import com.echofeed.post.comment.entity.projection.AdminCommentProjection;
import com.echofeed.post.comment.entity.projection.AdminCommentQueryParam;
import com.echofeed.post.comment.entity.projection.CommentPostCheckProjection;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentScene;
import com.echofeed.post.comment.enums.CommentStatus;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.echofeed.post.comment.manager.CommentTransactionManager;
import com.echofeed.post.comment.mapper.CommentAdminLogMapper;
import com.echofeed.post.comment.mapper.CommentAuditRecordMapper;
import com.echofeed.post.comment.mapper.CommentMapper;
import com.echofeed.post.comment.mapper.CommentPostStateMapper;
import com.echofeed.post.comment.mapper.CommentSceneSettingMapper;
import com.echofeed.post.comment.util.CommentContentRules;
import com.echofeed.post.comment.util.CommentSqlExceptionTranslator;
import com.echofeed.post.comment.vo.AdminAuditItemVO;
import com.echofeed.post.comment.vo.AdminAuthorVO;
import com.echofeed.post.comment.vo.AdminCommentDetailVO;
import com.echofeed.post.comment.vo.AdminCommentItemVO;
import com.echofeed.post.comment.vo.AdminManagePageVO;
import com.echofeed.post.comment.vo.AdminMutationVO;
import com.echofeed.post.comment.vo.AdminOperationItemVO;
import com.echofeed.post.comment.vo.AdminOperationPageVO;
import com.echofeed.post.comment.vo.CommentAdminPageVO;
import com.echofeed.post.comment.vo.CommentPinnedVO;
import com.echofeed.post.comment.vo.PostSettingMutationVO;
import com.echofeed.post.comment.vo.SceneSettingMutationVO;
import com.echofeed.post.comment.vo.SceneSettingVO;
import com.echofeed.post.common.ScoreReconcileHook;
import com.echofeed.post.common.SqlLikeUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 评论管理端业务服务（承接全部 15 条管理端接口）：
 * <ul>
 *     <li>帖子级置顶/取消置顶（三态 {@code JsonNullable} + CAS + 操作幂等）、单帖分页与帖子评论开关；</li>
 *     <li>主发现流与精选频道评论列表、详情（真实查询并填充最近最多 50 条 {@code auditRecords} 与 {@code recentOperations}）、
 *         治理动作状态机、操作日志分页与频道级全局/匿名开关管理。</li>
 * </ul>
 */
@Slf4j
@Service
public class AdminCommentService {

    private static final Set<String> DISCOVER_LIST_STATUSES = Set.of("all", "published", "userDeleted");
    private static final Set<String> FEATURED_LIST_STATUSES = Set.of(
            "all", "selected", "pendingSelection", "notSelected", "riskDeleted", "userDeleted"
    );
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final CommentMapper commentMapper;
    private final CommentPostStateMapper postStateMapper;
    private final CommentAuditRecordMapper auditRecordMapper;
    private final CommentAdminLogMapper adminLogMapper;
    private final CommentSceneSettingMapper sceneSettingMapper;
    private final CommentQueryService queryService;
    private final CommentSettingsManager settingsManager;
    private final CommentTransactionManager txManager;
    private final CommentConverter converter;
    private final ScoreReconcileHook scoreReconcileHook;
    private final ObjectMapper objectMapper;

    @Autowired
    public AdminCommentService(
            CommentMapper commentMapper,
            CommentPostStateMapper postStateMapper,
            CommentAuditRecordMapper auditRecordMapper,
            CommentAdminLogMapper adminLogMapper,
            CommentSceneSettingMapper sceneSettingMapper,
            CommentQueryService queryService,
            CommentSettingsManager settingsManager,
            CommentTransactionManager txManager,
            CommentConverter converter,
            ObjectProvider<ScoreReconcileHook> scoreReconcileHookProvider,
            ObjectMapper objectMapper
    ) {
        this(
                commentMapper,
                postStateMapper,
                auditRecordMapper,
                adminLogMapper,
                sceneSettingMapper,
                queryService,
                settingsManager,
                txManager,
                converter,
                scoreReconcileHookProvider != null ? scoreReconcileHookProvider.getIfAvailable() : null,
                objectMapper
        );
    }

    /**
     * 供单元测试直接构造。
     */
    public AdminCommentService(
            CommentMapper commentMapper,
            CommentPostStateMapper postStateMapper,
            CommentAuditRecordMapper auditRecordMapper,
            CommentAdminLogMapper adminLogMapper,
            CommentSceneSettingMapper sceneSettingMapper,
            CommentQueryService queryService,
            CommentSettingsManager settingsManager,
            CommentTransactionManager txManager,
            CommentConverter converter,
            ScoreReconcileHook scoreReconcileHook,
            ObjectMapper objectMapper
    ) {
        this.commentMapper = commentMapper;
        this.postStateMapper = postStateMapper;
        this.auditRecordMapper = auditRecordMapper;
        this.adminLogMapper = adminLogMapper;
        this.sceneSettingMapper = sceneSettingMapper;
        this.queryService = queryService;
        this.settingsManager = settingsManager;
        this.txManager = txManager != null ? txManager : CommentTransactionManager.noOp();
        this.converter = converter != null ? converter : CommentConverter.INSTANCE;
        this.scoreReconcileHook = scoreReconcileHook;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
    }

    /**
     * 帖子级置顶/取消置顶评论（支持显式 {@code null} 取消置顶与期望值 CAS 校验）。
     */
    public CommentPinnedVO pinComment(CommentActor actor, String scene, PinCommentReqDTO req) {
        requirePinPermission(actor);
        if (CommentScene.isFeatured(scene)) {
            throw CommentErrorCode.PERMISSION_DENIED.toException();
        }
        if (req == null
                || req.getPostId() == null || req.getPostId() <= 0L
                || req.getCommentId() == null || !req.getCommentId().isPresent()
                || req.getExpectedPinnedId() == null || !req.getExpectedPinnedId().isPresent()) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String clientRequestId = requireValidUuid(req.getClientRequestId());
        long postId = req.getPostId();
        Long targetPinId = req.getCommentId().get();
        Long expectedPinId = req.getExpectedPinnedId().get();
        if ((targetPinId != null && targetPinId <= 0L) || (expectedPinId != null && expectedPinId <= 0L)) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }

        Instant now = Instant.now();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        return txManager.executeWrite(() -> {
            CommentAdminLogEntity existing = adminLogMapper.selectByRequest(scene, actor.getId(), clientRequestId);
            if (existing != null) {
                verifyPinReplay(existing, postId, targetPinId);
                return new CommentPinnedVO(scene, postId, existing.getOldPinnedId(), existing.getNewPinnedId());
            }

            CommentPostCheckProjection post = postStateMapper.lockPostForShare(postId, CommentScene.DISCOVER.getAudience(), false);
            if (post == null || post.isDeleted() || post.getStatus() != 1) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }

            postStateMapper.insertIgnoreConflict(scene, postId, nowUtc, nowUtc);
            CommentPostStateEntity state = postStateMapper.lockStateForUpdate(scene, postId);
            if (state == null) {
                throw CommentErrorCode.INTERNAL_ERROR.toException();
            }

            Long currentPinId = state.getPinnedCommentId();
            if (!Objects.equals(currentPinId, expectedPinId)) {
                throw CommentErrorCode.PIN_CONFLICT.toException();
            }
            if (targetPinId != null && !commentMapper.existsActiveInPost(scene, postId, targetPinId)) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }

            postStateMapper.updatePinnedCommentId(scene, postId, targetPinId, nowUtc);

            CommentAdminLogEntity logEntity = buildAdminLog(
                    scene,
                    CommentConstants.LOG_SCOPE_COMMENT,
                    CommentConstants.LOG_ACTION_LEGACY_PIN,
                    postId,
                    targetPinId != null ? targetPinId : currentPinId,
                    actor,
                    clientRequestId,
                    currentPinId,
                    targetPinId,
                    toJson(Map.of("pinnedCommentId", currentPinId != null ? currentPinId : 0L)),
                    toJson(Map.of("pinnedCommentId", targetPinId != null ? targetPinId : 0L)),
                    nowUtc
            );
            CommentAdminLogEntity inserted = adminLogMapper.insertIgnoreConflictReturning(logEntity);
            if (inserted == null) {
                CommentAdminLogEntity winner = adminLogMapper.selectByRequest(scene, actor.getId(), clientRequestId);
                if (winner == null) {
                    throw CommentErrorCode.INTERNAL_ERROR.toException();
                }
                verifyPinReplay(winner, postId, targetPinId);
                return new CommentPinnedVO(scene, postId, winner.getOldPinnedId(), winner.getNewPinnedId());
            }
            return new CommentPinnedVO(scene, postId, currentPinId, targetPinId);
        });
    }

    /**
     * 管理端查询单帖评论分页列表（平铺附加帖子统计与当前置顶 ID）。
     */
    public CommentAdminPageVO listPostComments(
            CommentActor actor,
            String scene,
            long postId,
            long parentId,
            String cursor,
            String rankingContext
    ) {
        requireViewPermission(actor);
        if (CommentScene.isFeatured(scene)) {
            throw CommentErrorCode.PERMISSION_DENIED.toException();
        }
        return queryService.listAdminPostComments(actor, scene, postId, parentId, cursor, rankingContext);
    }

    /**
     * 更新精选频道单帖评论开关（含并发 23505 幂等胜出者回放）。
     */
    public PostSettingMutationVO updatePostCommentSetting(
            CommentActor actor,
            CommentScene scene,
            UpdatePostCommentSettingReqDTO req
    ) {
        requireManageSettingPermission(actor);
        if (req == null || req.getPostId() == null || req.getPostId() <= 0L || req.getEnabled() == null) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String clientRequestId = requireValidUuid(req.getClientRequestId());
        long postId = req.getPostId();
        boolean enabled = req.getEnabled();
        String sceneValue = scene.getValue();

        Instant now = Instant.now();
        long nowSec = now.getEpochSecond();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        return txManager.executeWrite(() -> {
            CommentAdminLogEntity existing = adminLogMapper.selectByRequest(sceneValue, actor.getId(), clientRequestId);
            if (existing != null) {
                return verifyAndReplayPostSetting(existing, postId, enabled);
            }

            CommentPostCheckProjection post = postStateMapper.lockPostForSettingUpdate(postId);
            if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }

            boolean oldEnabled = post.isCommentsEnabled();
            int updated = postStateMapper.updatePostCommentsEnabled(postId, enabled, nowSec);
            if (updated != 1) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }

            CommentAdminLogEntity logEntity = buildAdminLog(
                    sceneValue,
                    CommentConstants.LOG_SCOPE_POST,
                    CommentConstants.LOG_ACTION_SET_POST_COMMENTS_ENABLED,
                    postId,
                    null,
                    actor,
                    clientRequestId,
                    null,
                    null,
                    toJson(Map.of("commentsEnabled", oldEnabled)),
                    toJson(Map.of("commentsEnabled", enabled)),
                    nowUtc
            );
            try {
                CommentAdminLogEntity saved = adminLogMapper.insertReturning(logEntity);
                long opId = saved != null && saved.getId() != null ? saved.getId() : 0L;
                return new PostSettingMutationVO(opId, postId, enabled);
            } catch (RuntimeException ex) {
                if (!CommentSqlExceptionTranslator.isUniqueViolation(ex)) {
                    throw ex;
                }
                CommentAdminLogEntity winner = adminLogMapper.selectByRequest(sceneValue, actor.getId(), clientRequestId);
                if (winner == null) {
                    throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException(ex);
                }
                return verifyAndReplayPostSetting(winner, postId, enabled);
            }
        });
    }

    /**
     * 管理后台按场景多条件分页查询评论列表（在 {@code REPEATABLE_READ} 事务内锁定快照 ID）。
     */
    public AdminManagePageVO listManageComments(CommentActor actor, CommentScene scene, AdminManageListReqDTO req) {
        requireViewPermission(actor);
        AdminManageListReqDTO safeReq = req != null ? req : new AdminManageListReqDTO();
        String sceneValue = scene.getValue();
        CommentSettingsSnapshot settings = settingsManager.settingsFor(sceneValue);

        int page = safeReq.pageOrDefault();
        int pageSize = safeReq.pageSizeOrDefault();
        if (page < 1 || page > settings.adminMaxPage() || pageSize < 1 || pageSize > settings.adminMaxPageSize()) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String status = (safeReq.getStatus() == null || safeReq.getStatus().isBlank())
                ? "all"
                : safeReq.getStatus().trim();
        Set<String> allowedStatuses = scene == CommentScene.FEATURED ? FEATURED_LIST_STATUSES : DISCOVER_LIST_STATUSES;
        if (!allowedStatuses.contains(status)) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }

        String commentKw = safeReq.getCommentKeyword() != null ? safeReq.getCommentKeyword().trim() : "";
        String postKw = safeReq.getPostKeyword() != null ? safeReq.getPostKeyword().trim() : "";
        if (CommentContentRules.graphemeClusterCount(commentKw) > settings.adminMaxKeyword()
                || CommentContentRules.graphemeClusterCount(postKw) > settings.adminMaxKeyword()) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }

        LocalDateTime createdFromUtc = parseOptionalUtcTimestamp(safeReq.getCreatedFrom());
        LocalDateTime createdToUtc = parseOptionalUtcTimestamp(safeReq.getCreatedTo());
        if (createdFromUtc != null && createdToUtc != null && createdFromUtc.isAfter(createdToUtc)) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }

        String escapedCommentKw = commentKw.isEmpty() ? "" : SqlLikeUtils.escapeLike(commentKw);
        String escapedPostKw = postKw.isEmpty() ? "" : SqlLikeUtils.escapeLike(postKw);
        int offset = (page - 1) * pageSize;

        return txManager.executeRead(() -> {
            long snapshotId = safeReq.snapshotIdOrZero() > 0L
                    ? safeReq.snapshotIdOrZero()
                    : commentMapper.selectMaxIdByScene(sceneValue);

            AdminCommentQueryParam param = AdminCommentQueryParam.builder()
                    .scene(sceneValue)
                    .snapshotId(snapshotId)
                    .status(status)
                    .escapedCommentKeyword(escapedCommentKw)
                    .escapedPostKeyword(escapedPostKw)
                    .isFeatured(safeReq.getIsFeatured())
                    .userId(safeReq.userIdOrZero())
                    .spaceId(safeReq.spaceIdOrZero())
                    .createdFromUtc(createdFromUtc)
                    .createdToUtc(createdToUtc)
                    .audience(scene.getAudience())
                    .limit(pageSize)
                    .offset(offset)
                    .build();

            long total = commentMapper.countAdminComments(param);
            List<AdminCommentProjection> rows = total > 0L ? commentMapper.selectAdminComments(param) : List.of();
            List<AdminCommentItemVO> items = new ArrayList<>(rows.size());
            for (AdminCommentProjection row : rows) {
                items.add(toAdminCommentItemVO(row, scene, actor));
            }
            return new AdminManagePageVO(items, total, page, pageSize, snapshotId);
        });
    }

    /**
     * 查询管理后台单条评论详情：
     * 严格修复历史缺陷，真实查询并按时间倒序填充最近最多 50 条 {@code auditRecords} 与 {@code recentOperations}。
     */
    public AdminCommentDetailVO getCommentDetail(CommentActor actor, CommentScene scene, long commentId) {
        requireViewPermission(actor);
        if (commentId <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String sceneValue = scene.getValue();

        return txManager.executeRead(() -> {
            AdminCommentProjection row = commentMapper.selectAdminCommentDetail(sceneValue, commentId, scene.getAudience());
            if (row == null || row.getComment() == null) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }
            AdminCommentItemVO baseItem = toAdminCommentItemVO(row, scene, actor);
            AdminCommentDetailVO detail = converter.toAdminDetailBase(baseItem);

            List<CommentAuditRecordEntity> rawAudits = auditRecordMapper.selectRecentByCommentId(
                    sceneValue, commentId, CommentConstants.ADMIN_DETAIL_SUBLIST_LIMIT);
            List<AdminAuditItemVO> auditItems = new ArrayList<>(rawAudits != null ? rawAudits.size() : 0);
            if (rawAudits != null) {
                for (CommentAuditRecordEntity audit : rawAudits) {
                    auditItems.add(converter.toAdminAuditItemVO(audit));
                }
            }
            detail.setAuditRecords(auditItems);

            List<CommentAdminLogEntity> rawOps = adminLogMapper.selectOperationsByComment(
                    sceneValue, commentId, CommentConstants.ADMIN_DETAIL_SUBLIST_LIMIT, 0);
            List<AdminOperationItemVO> opItems = new ArrayList<>(rawOps != null ? rawOps.size() : 0);
            if (rawOps != null) {
                for (CommentAdminLogEntity op : rawOps) {
                    opItems.add(toAdminOperationItemVO(op));
                }
            }
            detail.setRecentOperations(opItems);
            return detail;
        });
    }

    /**
     * 执行管理后台评论治理动作（discover 支持 pin/unpin，featured 支持 select/notSelect/unselect/riskDelete/restore）。
     */
    public AdminMutationVO executeCommentAction(CommentActor actor, CommentScene scene, AdminCommentActionReqDTO req) {
        // 严格优先校验参数合法性（修复原 featured 场景 commentId <= 0 误抛 403 permission_denied 缺陷）
        if (req == null || req.getCommentId() == null || req.getCommentId() <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        requirePinPermission(actor);
        String action = req.getAction() != null ? req.getAction().trim() : "";
        if (action.isEmpty()) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String clientRequestId = requireValidUuid(req.getClientRequestId());

        if (scene == CommentScene.FEATURED) {
            return executeFeaturedAction(actor, req.getCommentId(), action, clientRequestId, req.expectedVersionOrZero());
        }
        return executeDiscoverAction(actor, req.getCommentId(), action, clientRequestId, req.expectedPinnedCommentIdOrZero());
    }

    /**
     * 分页查询单条评论的管理操作审计日志。
     */
    public AdminOperationPageVO listCommentOperations(
            CommentActor actor,
            CommentScene scene,
            AdminCommentOperationsReqDTO req
    ) {
        requireViewPermission(actor);
        if (req == null || req.getCommentId() == null || req.getCommentId() <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String sceneValue = scene.getValue();
        CommentSettingsSnapshot settings = settingsManager.settingsFor(sceneValue);
        int page = req.pageOrDefault();
        int pageSize = req.pageSizeOrDefault();
        if (page < 1 || page > settings.adminMaxPage() || pageSize < 1 || pageSize > settings.adminMaxPageSize()) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        long commentId = req.getCommentId();
        int offset = (page - 1) * pageSize;

        return txManager.executeRead(() -> {
            if (!commentMapper.existsAdminComment(sceneValue, commentId)) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }
            long total = adminLogMapper.countOperationsByComment(sceneValue, commentId);
            List<CommentAdminLogEntity> logs = total > 0L
                    ? adminLogMapper.selectOperationsByComment(sceneValue, commentId, pageSize, offset)
                    : List.of();
            List<AdminOperationItemVO> items = new ArrayList<>(logs.size());
            for (CommentAdminLogEntity logEntity : logs) {
                items.add(toAdminOperationItemVO(logEntity));
            }
            return new AdminOperationPageVO(items, total, page, pageSize);
        });
    }

    /**
     * 查询频道级评论开关与匿名发评配置。
     */
    public SceneSettingVO getSceneSetting(CommentActor actor, CommentScene scene) {
        requireViewPermission(actor);
        String sceneValue = scene.getValue();
        return txManager.executeRead(() -> {
            CommentSceneSettingEntity entity = sceneSettingMapper.selectActiveByScene(sceneValue);
            if (entity == null) {
                throw CommentErrorCode.CONFIGURATION_UNAVAILABLE.toException();
            }
            SceneSettingVO vo = converter.toSceneSettingVO(entity);
            String operatorName = adminLogMapper.selectLatestSceneOperatorName(sceneValue);
            vo.setOperatorName(operatorName != null ? operatorName : "");
            return vo;
        });
    }

    /**
     * 更新频道级评论开关与匿名发评配置（精选频道严禁传入 {@code newAnonymousEnabled}）。
     */
    public SceneSettingMutationVO updateSceneSetting(
            CommentActor actor,
            CommentScene scene,
            UpdateSceneSettingReqDTO req
    ) {
        requireManageSettingPermission(actor);
        if (req == null || req.getEnabled() == null || req.getExpectedVersion() == null || req.getExpectedVersion() < 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        if (scene != CommentScene.DISCOVER && req.getNewAnonymousEnabled() != null) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String clientRequestId = requireValidUuid(req.getClientRequestId());
        String sceneValue = scene.getValue();
        boolean nextEnabled = req.getEnabled();
        Boolean reqNewAnon = req.getNewAnonymousEnabled();
        long expectedVersion = req.getExpectedVersion();

        Instant now = Instant.now();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        return txManager.executeWrite(() -> {
            CommentAdminLogEntity existing = adminLogMapper.selectByRequest(sceneValue, actor.getId(), clientRequestId);
            if (existing != null) {
                CommentSceneSettingEntity current = sceneSettingMapper.selectActiveByScene(sceneValue);
                return verifyAndReplaySceneSetting(existing, current, nextEnabled, reqNewAnon);
            }

            CommentSceneSettingEntity current = sceneSettingMapper.lockBySceneForUpdate(sceneValue);
            if (current == null) {
                throw CommentErrorCode.CONFIGURATION_UNAVAILABLE.toException();
            }
            long currentVersion = current.getVersion() != null ? current.getVersion() : 0L;
            if (currentVersion != expectedVersion) {
                throw CommentErrorCode.VERSION_CONFLICT.toException();
            }

            boolean updateAnonymous = scene == CommentScene.DISCOVER && reqNewAnon != null;
            boolean finalAnon = updateAnonymous ? reqNewAnon : Boolean.TRUE.equals(current.getNewAnonymousEnabled());
            OffsetDateTime anonFirstEnabledAt = current.getAnonymousFirstEnabledAt();
            if (updateAnonymous && Boolean.TRUE.equals(reqNewAnon) && anonFirstEnabledAt == null) {
                anonFirstEnabledAt = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
            }

            long nextVersion = currentVersion + 1L;
            int updated = sceneSettingMapper.updateWithVersionCas(
                    current.getId(),
                    expectedVersion,
                    nextEnabled,
                    nextVersion,
                    nowUtc,
                    updateAnonymous,
                    finalAnon,
                    anonFirstEnabledAt
            );
            if (updated != 1) {
                throw CommentErrorCode.VERSION_CONFLICT.toException();
            }

            Map<String, Object> beforeMap = new LinkedHashMap<>();
            beforeMap.put("enabled", Boolean.TRUE.equals(current.getEnabled()));
            beforeMap.put("newAnonymousEnabled", Boolean.TRUE.equals(current.getNewAnonymousEnabled()));
            beforeMap.put("version", currentVersion);

            Map<String, Object> afterMap = new LinkedHashMap<>();
            afterMap.put("enabled", nextEnabled);
            afterMap.put("newAnonymousEnabled", finalAnon);
            afterMap.put("version", nextVersion);

            CommentAdminLogEntity logEntity = buildAdminLog(
                    sceneValue,
                    CommentConstants.LOG_SCOPE_SCENE,
                    CommentConstants.LOG_ACTION_SET_SCENE_ENABLED,
                    null,
                    null,
                    actor,
                    clientRequestId,
                    null,
                    null,
                    toJson(beforeMap),
                    toJson(afterMap),
                    nowUtc
            );

            CommentAdminLogEntity saved;
            try {
                saved = adminLogMapper.insertReturning(logEntity);
            } catch (RuntimeException ex) {
                if (!CommentSqlExceptionTranslator.isUniqueViolation(ex)) {
                    throw ex;
                }
                throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException(ex);
            }

            current.setEnabled(nextEnabled);
            current.setNewAnonymousEnabled(finalAnon);
            current.setAnonymousFirstEnabledAt(anonFirstEnabledAt);
            current.setVersion(nextVersion);
            current.setUpdatedAt(nowUtc);

            SceneSettingMutationVO vo = converter.toSceneSettingMutationVO(current);
            vo.setOperationId(saved != null && saved.getId() != null ? saved.getId() : 0L);
            return vo;
        });
    }

    // ==================== 内部治理状态机与辅助映射 ====================

    private AdminMutationVO executeDiscoverAction(
            CommentActor actor,
            long commentId,
            String action,
            String clientRequestId,
            long expectedPinnedCommentId
    ) {
        if (!"pin".equals(action) && !"unpin".equals(action)) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String sceneValue = CommentConstants.SCENE_DISCOVER;
        Instant now = Instant.now();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        return txManager.executeWrite(() -> {
            CommentAdminLogEntity existing = adminLogMapper.selectByRequest(sceneValue, actor.getId(), clientRequestId);
            if (existing != null) {
                return verifyAndReplayDiscoverAction(existing, commentId, action);
            }

            CommentEntity comment = commentMapper.selectBySceneAndId(sceneValue, commentId);
            if (comment == null || comment.getDeleted() == null || comment.getDeleted() != 0
                    || comment.getStatus() == null || comment.getStatus() != CommentConstants.STATUS_PUBLISHED) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }

            long postId = comment.getPostId();
            CommentPostCheckProjection post = postStateMapper.lockPostForShare(postId, CommentScene.DISCOVER.getAudience(), false);
            if (post == null || post.isDeleted() || post.getStatus() != 1) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }

            postStateMapper.insertIgnoreConflict(sceneValue, postId, nowUtc, nowUtc);
            CommentPostStateEntity state = postStateMapper.lockStateForUpdate(sceneValue, postId);
            if (state == null) {
                throw CommentErrorCode.INTERNAL_ERROR.toException();
            }
            if (!commentMapper.existsActiveInPost(sceneValue, postId, commentId)) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }

            long currentPin = state.getPinnedCommentId() != null ? state.getPinnedCommentId() : 0L;
            if (currentPin != expectedPinnedCommentId) {
                throw CommentErrorCode.PIN_CONFLICT.toException();
            }
            Long newPinObj = "pin".equals(action) ? commentId : null;
            if ("unpin".equals(action) && currentPin != commentId) {
                throw CommentErrorCode.PIN_CONFLICT.toException();
            }

            postStateMapper.updatePinnedCommentId(sceneValue, postId, newPinObj, nowUtc);

            CommentAdminLogEntity logEntity = buildAdminLog(
                    sceneValue,
                    CommentConstants.LOG_SCOPE_COMMENT,
                    action,
                    postId,
                    commentId,
                    actor,
                    clientRequestId,
                    currentPin > 0L ? currentPin : null,
                    newPinObj,
                    toJson(Map.of("pinnedCommentId", currentPin)),
                    toJson(Map.of("pinnedCommentId", newPinObj != null ? newPinObj : 0L)),
                    nowUtc
            );
            CommentAdminLogEntity saved;
            try {
                saved = adminLogMapper.insertReturning(logEntity);
            } catch (RuntimeException ex) {
                if (!CommentSqlExceptionTranslator.isUniqueViolation(ex)) {
                    throw ex;
                }
                throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException(ex);
            }

            AdminMutationVO vo = new AdminMutationVO();
            vo.setOperationId(saved != null && saved.getId() != null ? saved.getId() : 0L);
            vo.setCommentId(commentId);
            vo.setOldPinnedCommentId(currentPin);
            vo.setNewPinnedCommentId(newPinObj != null ? newPinObj : 0L);
            vo.setStatus("published");
            return vo;
        });
    }

    private AdminMutationVO executeFeaturedAction(
            CommentActor actor,
            long commentId,
            String action,
            String clientRequestId,
            long expectedVersion
    ) {
        if (!Set.of("select", "notSelect", "unselect", "riskDelete", "restore").contains(action)) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        String sceneValue = CommentConstants.SCENE_FEATURED;
        Instant now = Instant.now();
        long nowSec = now.getEpochSecond();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        FeaturedActionTxResult txRes = txManager.executeWrite(() -> {
            CommentAdminLogEntity existing = adminLogMapper.selectByRequest(sceneValue, actor.getId(), clientRequestId);
            if (existing != null) {
                return new FeaturedActionTxResult(verifyAndReplayFeaturedAction(existing, commentId, action), false);
            }

            CommentEntity pre = commentMapper.selectBySceneAndId(sceneValue, commentId);
            if (pre == null) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }

            long postId = pre.getPostId();
            CommentPostCheckProjection post = postStateMapper.lockPostForShare(postId, CommentScene.FEATURED.getAudience(), true);
            if (post == null || post.isDeleted() || post.getStatus() != 1 || !post.isVisible()) {
                throw CommentErrorCode.POST_UNAVAILABLE.toException();
            }

            postStateMapper.insertIgnoreConflict(sceneValue, postId, nowUtc, nowUtc);
            postStateMapper.lockStateForUpdate(sceneValue, postId);

            CommentEntity target = commentMapper.lockBySceneAndIdForUpdate(sceneValue, commentId);
            if (target == null || (target.getDeleted() != null && target.getDeleted() != 0)) {
                throw CommentErrorCode.COMMENT_UNAVAILABLE.toException();
            }

            long currentVersion = target.getManageVersion() != null ? target.getManageVersion() : 0L;
            if (currentVersion != expectedVersion) {
                throw CommentErrorCode.VERSION_CONFLICT.toException();
            }

            int oldStatus = target.getStatus() != null ? target.getStatus() : 0;
            FeaturedTransition transition = resolveFeaturedTransition(oldStatus, action);
            long nextVersion = currentVersion + 1L;
            Long selectedAt = "select".equals(action) ? nowSec : null;

            int updated = commentMapper.updateFeaturedAdminStatus(
                    sceneValue, commentId, oldStatus, expectedVersion, transition.nextStatus(), nextVersion, selectedAt, nowUtc);
            if (updated != 1) {
                throw CommentErrorCode.VERSION_CONFLICT.toException();
            }

            if (transition.publicCountDelta() != 0) {
                int adj = postStateMapper.adjustFeaturedCounts(sceneValue, postId, transition.publicCountDelta(), nowUtc);
                if (adj != 1) {
                    throw CommentErrorCode.INTERNAL_ERROR.toException();
                }
            }

            String oldStatusName = CommentStatus.featuredNameOf(oldStatus);
            String nextStatusName = CommentStatus.featuredNameOf(transition.nextStatus());

            CommentAdminLogEntity logEntity = buildAdminLog(
                    sceneValue,
                    CommentConstants.LOG_SCOPE_COMMENT,
                    action,
                    postId,
                    commentId,
                    actor,
                    clientRequestId,
                    null,
                    null,
                    toJson(Map.of("status", oldStatusName, "version", currentVersion)),
                    toJson(Map.of("status", nextStatusName, "version", nextVersion)),
                    nowUtc
            );
            CommentAdminLogEntity saved;
            try {
                saved = adminLogMapper.insertReturning(logEntity);
            } catch (RuntimeException ex) {
                if (!CommentSqlExceptionTranslator.isUniqueViolation(ex)) {
                    throw ex;
                }
                throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException(ex);
            }

            AdminMutationVO vo = new AdminMutationVO();
            vo.setOperationId(saved != null && saved.getId() != null ? saved.getId() : 0L);
            vo.setCommentId(commentId);
            vo.setVersion(nextVersion);
            vo.setStatus(nextStatusName);

            boolean shouldNotifyScoreRemoval = "riskDelete".equals(action) && oldStatus == CommentConstants.STATUS_PUBLISHED;
            return new FeaturedActionTxResult(vo, shouldNotifyScoreRemoval);
        });

        if (txRes.shouldNotifyScoreRemoval() && scoreReconcileHook != null) {
            try {
                scoreReconcileHook.onCommentRemoved(commentId, OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
            } catch (RuntimeException ex) {
                log.warn("管理端风控删除后触发贡献积分回滚失败 commentId={}: {}", commentId, ex.getMessage());
            }
        }
        return txRes.mutation();
    }

    private static FeaturedTransition resolveFeaturedTransition(int oldStatus, String action) {
        return switch (action) {
            case "select" -> {
                if (oldStatus == CommentConstants.STATUS_PENDING_SELECTION || oldStatus == CommentConstants.STATUS_NOT_SELECTED) {
                    yield new FeaturedTransition(CommentConstants.STATUS_PUBLISHED, 1);
                }
                throw CommentErrorCode.STATE_CONFLICT.toException();
            }
            case "notSelect" -> {
                if (oldStatus == CommentConstants.STATUS_PENDING_SELECTION) {
                    yield new FeaturedTransition(CommentConstants.STATUS_NOT_SELECTED, 0);
                }
                throw CommentErrorCode.STATE_CONFLICT.toException();
            }
            case "unselect" -> {
                if (oldStatus == CommentConstants.STATUS_PUBLISHED) {
                    yield new FeaturedTransition(CommentConstants.STATUS_NOT_SELECTED, -1);
                }
                throw CommentErrorCode.STATE_CONFLICT.toException();
            }
            case "riskDelete" -> {
                if (oldStatus == CommentConstants.STATUS_PUBLISHED) {
                    yield new FeaturedTransition(CommentConstants.STATUS_RISK_DELETED, -1);
                }
                if (oldStatus == CommentConstants.STATUS_PENDING_SELECTION || oldStatus == CommentConstants.STATUS_NOT_SELECTED) {
                    yield new FeaturedTransition(CommentConstants.STATUS_RISK_DELETED, 0);
                }
                throw CommentErrorCode.STATE_CONFLICT.toException();
            }
            case "restore" -> {
                if (oldStatus == CommentConstants.STATUS_RISK_DELETED) {
                    yield new FeaturedTransition(CommentConstants.STATUS_PENDING_SELECTION, 0);
                }
                throw CommentErrorCode.STATE_CONFLICT.toException();
            }
            default -> throw CommentErrorCode.INVALID_ARGUMENT.toException();
        };
    }

    private AdminCommentItemVO toAdminCommentItemVO(AdminCommentProjection row, CommentScene scene, CommentActor actor) {
        AdminCommentItemVO vo = converter.toAdminCommentItemBase(row);
        CommentEntity c = row.getComment();
        int statusCode = c.getStatus() != null ? c.getStatus() : 0;
        boolean deleted = c.getDeleted() != null && c.getDeleted() != 0;

        if (scene == CommentScene.FEATURED) {
            vo.setStatus(deleted ? "userDeleted" : CommentStatus.featuredNameOf(statusCode));
            vo.setAllowedActions(computeFeaturedAllowedActions(statusCode, deleted, row.isPostOperable(), actor));
        } else {
            vo.setStatus(deleted ? "userDeleted" : "published");
            vo.setAllowedActions(computeDiscoverAllowedActions(vo.isPinned(), deleted, row.isPostOperable(), actor));
        }

        if (Boolean.TRUE.equals(c.getAnonymous())) {
            vo.setRealAuthor(new AdminAuthorVO(
                    c.getAuthorId() != null ? c.getAuthorId() : 0L,
                    c.getAuthorName() != null ? c.getAuthorName() : "",
                    c.getAuthorAvatarUrl() != null ? c.getAuthorAvatarUrl() : "",
                    c.getAuthorSpaceId() != null ? c.getAuthorSpaceId() : 0L,
                    c.getAuthorSpaceName() != null ? c.getAuthorSpaceName() : ""
            ));
        }
        return vo;
    }

    private static List<String> computeDiscoverAllowedActions(
            boolean pinned,
            boolean deleted,
            boolean postOperable,
            CommentActor actor
    ) {
        if (deleted || !postOperable || actor == null || !actor.isCanPin()) {
            return List.of();
        }
        return pinned ? List.of("unpin") : List.of("pin");
    }

    private static List<String> computeFeaturedAllowedActions(
            int statusCode,
            boolean deleted,
            boolean postOperable,
            CommentActor actor
    ) {
        if (deleted || !postOperable || actor == null || !actor.isCanPin()) {
            return List.of();
        }
        return switch (statusCode) {
            case CommentConstants.STATUS_PENDING_SELECTION -> List.of("select", "notSelect", "riskDelete");
            case CommentConstants.STATUS_PUBLISHED -> List.of("unselect", "riskDelete");
            case CommentConstants.STATUS_NOT_SELECTED -> List.of("select", "riskDelete");
            case CommentConstants.STATUS_RISK_DELETED -> List.of("restore");
            default -> List.of();
        };
    }

    private AdminOperationItemVO toAdminOperationItemVO(CommentAdminLogEntity entity) {
        AdminOperationItemVO vo = converter.toAdminOperationItemBase(entity);
        vo.setBeforeState(parseJsonMap(entity.getBeforeState()));
        vo.setAfterState(parseJsonMap(entity.getAfterState()));
        return vo;
    }

    private Map<String, Object> parseJsonMap(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return null;
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(rawJson, MAP_TYPE);
            return (parsed != null && !parsed.isEmpty()) ? parsed : null;
        } catch (Exception ex) {
            log.warn("解析管理操作日志 JSONB 状态失败: {}", ex.getMessage());
            return null;
        }
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException ex) {
            throw CommentErrorCode.INTERNAL_ERROR.toException(ex);
        }
    }

    private static void verifyPinReplay(CommentAdminLogEntity existing, long postId, Long targetPinId) {
        if (!CommentConstants.LOG_ACTION_LEGACY_PIN.equals(existing.getAction())
                || existing.getPostId() == null || existing.getPostId() != postId
                || !Objects.equals(existing.getNewPinnedId(), targetPinId)) {
            throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException();
        }
    }

    private PostSettingMutationVO verifyAndReplayPostSetting(
            CommentAdminLogEntity existing,
            long postId,
            boolean requestedEnabled
    ) {
        if (!CommentConstants.LOG_ACTION_SET_POST_COMMENTS_ENABLED.equals(existing.getAction())
                || existing.getPostId() == null || existing.getPostId() != postId) {
            throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException();
        }
        Map<String, Object> after = parseJsonMap(existing.getAfterState());
        Boolean storedEnabled = after != null && after.get("commentsEnabled") instanceof Boolean b ? b : null;
        if (storedEnabled == null || storedEnabled != requestedEnabled) {
            throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException();
        }
        return new PostSettingMutationVO(existing.getId() != null ? existing.getId() : 0L, postId, storedEnabled);
    }

    private AdminMutationVO verifyAndReplayDiscoverAction(CommentAdminLogEntity existing, long commentId, String action) {
        if (!action.equals(existing.getAction())
                || existing.getCommentId() == null || existing.getCommentId() != commentId) {
            throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException();
        }
        AdminMutationVO vo = new AdminMutationVO();
        vo.setOperationId(existing.getId() != null ? existing.getId() : 0L);
        vo.setCommentId(commentId);
        vo.setOldPinnedCommentId(existing.getOldPinnedId() != null ? existing.getOldPinnedId() : 0L);
        vo.setNewPinnedCommentId(existing.getNewPinnedId() != null ? existing.getNewPinnedId() : 0L);
        vo.setStatus("published");
        return vo;
    }

    private AdminMutationVO verifyAndReplayFeaturedAction(CommentAdminLogEntity existing, long commentId, String action) {
        if (!action.equals(existing.getAction())
                || existing.getCommentId() == null || existing.getCommentId() != commentId) {
            throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException();
        }
        Map<String, Object> after = parseJsonMap(existing.getAfterState());
        String status = after != null && after.get("status") instanceof String s ? s : "";
        long version = after != null && after.get("version") instanceof Number n ? n.longValue() : 0L;

        AdminMutationVO vo = new AdminMutationVO();
        vo.setOperationId(existing.getId() != null ? existing.getId() : 0L);
        vo.setCommentId(commentId);
        vo.setVersion(version);
        vo.setStatus(status);
        return vo;
    }

    private SceneSettingMutationVO verifyAndReplaySceneSetting(
            CommentAdminLogEntity existing,
            CommentSceneSettingEntity current,
            boolean requestedEnabled,
            Boolean requestedAnon
    ) {
        if (!CommentConstants.LOG_ACTION_SET_SCENE_ENABLED.equals(existing.getAction())) {
            throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException();
        }
        Map<String, Object> after = parseJsonMap(existing.getAfterState());
        Boolean storedEnabled = after != null && after.get("enabled") instanceof Boolean b ? b : null;
        if (storedEnabled == null || storedEnabled != requestedEnabled) {
            throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException();
        }
        if (requestedAnon != null) {
            Boolean storedAnon = after.get("newAnonymousEnabled") instanceof Boolean b ? b : null;
            if (storedAnon == null || !storedAnon.equals(requestedAnon)) {
                throw CommentErrorCode.IDEMPOTENCY_CONFLICT.toException();
            }
        }
        SceneSettingMutationVO vo = current != null
                ? converter.toSceneSettingMutationVO(current)
                : new SceneSettingMutationVO();
        vo.setOperationId(existing.getId() != null ? existing.getId() : 0L);
        vo.setEnabled(storedEnabled);
        if (after.get("newAnonymousEnabled") instanceof Boolean b) {
            vo.setNewAnonymousEnabled(b);
        }
        if (after.get("version") instanceof Number n) {
            vo.setVersion(n.longValue());
        }
        return vo;
    }

    private static CommentAdminLogEntity buildAdminLog(
            String scene,
            String scope,
            String action,
            Long postId,
            Long commentId,
            CommentActor actor,
            String clientRequestId,
            Long oldPinnedId,
            Long newPinnedId,
            String beforeStateJson,
            String afterStateJson,
            LocalDateTime nowUtc
    ) {
        CommentAdminLogEntity entity = new CommentAdminLogEntity();
        entity.setScene(scene);
        entity.setScope(scope);
        entity.setAction(action);
        entity.setPostId(postId);
        entity.setCommentId(commentId);
        entity.setOperatorId(actor.getId());
        entity.setOperatorName(actor.getName() != null ? actor.getName() : "");
        entity.setClientRequestId(clientRequestId);
        entity.setOldPinnedId(oldPinnedId);
        entity.setNewPinnedId(newPinnedId);
        entity.setBeforeState(beforeStateJson);
        entity.setAfterState(afterStateJson);
        entity.setCreatedAt(nowUtc);
        return entity;
    }

    private static LocalDateTime parseOptionalUtcTimestamp(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            return OffsetDateTime.parse(trimmed).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(trimmed).atZone(ZoneOffset.UTC).toLocalDateTime();
            } catch (DateTimeParseException ex) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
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

    private static void requireViewPermission(CommentActor actor) {
        if (actor == null || !actor.isCanView()) {
            throw CommentErrorCode.PERMISSION_DENIED.toException();
        }
    }

    private static void requirePinPermission(CommentActor actor) {
        if (actor == null || !actor.isCanPin()) {
            throw CommentErrorCode.PERMISSION_DENIED.toException();
        }
    }

    private static void requireManageSettingPermission(CommentActor actor) {
        if (actor == null || !actor.isCanManageSetting()) {
            throw CommentErrorCode.PERMISSION_DENIED.toException();
        }
    }

    private record FeaturedTransition(int nextStatus, int publicCountDelta) {
    }

    private record FeaturedActionTxResult(AdminMutationVO mutation, boolean shouldNotifyScoreRemoval) {
    }
}
