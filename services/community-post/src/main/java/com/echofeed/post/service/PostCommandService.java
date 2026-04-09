package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.echofeed.api.account.dto.UserInfoDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.id.IdGenerator;
import io.github.kuebyte.base.mybatis.typehandler.SmallIntArrayTypeHandler;
import com.echofeed.post.common.FlexibleTimeParser;
import com.echofeed.post.common.ScoreReconcileHook;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.converter.PostConverter;
import com.echofeed.post.dto.post.AdminCreatePostReqDTO;
import com.echofeed.post.dto.post.AdminUpdatePostReqDTO;
import com.echofeed.post.dto.post.CreateOwnPostReqDTO;
import com.echofeed.post.dto.post.UpdateOwnPostReqDTO;
import com.echofeed.post.entity.MediaItem;
import com.echofeed.post.entity.MediaListJsonbTypeHandler;
import com.echofeed.post.entity.PostAdminLogEntity;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostPublishTaskEntity;
import com.echofeed.post.entity.PostScenePinEntity;
import com.echofeed.post.entity.PostTagRelationEntity;
import com.echofeed.post.enums.ContentSource;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.enums.PostType;
import com.echofeed.post.enums.PublishMode;
import com.echofeed.post.enums.PublishTaskStatus;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.enums.UnpublishReason;
import com.echofeed.post.manager.PostCacheManager;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.mapper.PostAdminLogMapper;
import com.echofeed.post.mapper.PostMapper;
import com.echofeed.post.mapper.PostPublishTaskMapper;
import com.echofeed.post.mapper.PostScenePinMapper;
import com.echofeed.post.mapper.PostStatisticsMapper;
import com.echofeed.post.mapper.PostTagRelationMapper;
import com.echofeed.post.mq.PostChangeEvent;
import com.echofeed.post.mq.PostEventPublisher;
import com.echofeed.post.vo.post.CreatePostVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 帖子写路径命令服务（C 端与管理端发帖/编辑/上下架/删除/定时发布）：
 * <ul>
 *     <li>严守事务边界：所有 {@link AccountManager} OpenFeign RPC 全部前置在数据库事务之外；</li>
 *     <li>所有 Redis 缓存失效、Kafka 事件推送与积分对账钩子均通过 {@link PostTransactionHelper#afterCommit} 在提交后触发；</li>
 *     <li>C 端发帖/编辑使用独立隔离 DTO，物理阻断运营字段注入，且 C 端定时发布强制要求 {@code X-Idempotency-Key}；</li>
 *     <li>{@link #unpublishPost} 将 {@code reasonNote} 落盘至 {@code tbl_community_comment_admin_logs}（零 DDL）。</li>
 * </ul>
 */
@Slf4j
@Service
public class PostCommandService {

    private final PostMapper postMapper;
    private final PostTagRelationMapper tagRelMapper;
    private final PostStatisticsMapper statisticsMapper;
    private final PostScenePinMapper scenePinMapper;
    private final PostPublishTaskMapper publishTaskMapper;
    private final PostAdminLogMapper postAdminLogMapper;
    private final TagService tagService;
    private final ClueService clueService;
    private final PostCacheManager postCacheManager;
    private final PostEventPublisher eventPublisher;
    private final AccountManager accountManager;
    private final IdGenerator idGenerator;
    private final PostTransactionHelper txHelper;
    private final PostConverter postConverter;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<ScoreReconcileHook> scoreHookProvider;

    @Autowired
    public PostCommandService(
            PostMapper postMapper,
            PostTagRelationMapper tagRelMapper,
            PostStatisticsMapper statisticsMapper,
            PostScenePinMapper scenePinMapper,
            PostPublishTaskMapper publishTaskMapper,
            PostAdminLogMapper postAdminLogMapper,
            TagService tagService,
            ClueService clueService,
            PostCacheManager postCacheManager,
            PostEventPublisher eventPublisher,
            AccountManager accountManager,
            IdGenerator idGenerator,
            PostTransactionHelper txHelper,
            PostConverter postConverter,
            ObjectMapper objectMapper,
            ObjectProvider<ScoreReconcileHook> scoreHookProvider
    ) {
        this.postMapper = postMapper;
        this.tagRelMapper = tagRelMapper;
        this.statisticsMapper = statisticsMapper;
        this.scenePinMapper = scenePinMapper;
        this.publishTaskMapper = publishTaskMapper;
        this.postAdminLogMapper = postAdminLogMapper;
        this.tagService = tagService;
        this.clueService = clueService;
        this.postCacheManager = postCacheManager;
        this.eventPublisher = eventPublisher;
        this.accountManager = accountManager;
        this.idGenerator = idGenerator;
        this.txHelper = txHelper;
        this.postConverter = postConverter;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.scoreHookProvider = scoreHookProvider;
    }

    // ==================== C 端发帖 / 编辑 / 删除 ====================

    /**
     * C 端创建自有帖子（物理隔离运营字段；外部作者与空间名 RPC 全部前置在事务外；定时发布强制校验幂等键）。
     */
    public CreatePostVO createOwnPost(
            CreateOwnPostReqDTO ownReq,
            long actorUserId,
            String actorRole,
            long actorPrimarySpaceId,
            String idempotencyKey,
            String requestId
    ) {
        if (actorUserId <= 0L) {
            throw new BusinessException(PostErrorCode.UN_LOGIN, "未登录");
        }
        AdminCreatePostReqDTO req = postConverter.toInternalCreateReq(ownReq != null ? ownReq : new CreateOwnPostReqDTO());
        // C 端固定由服务端决定内容来源、投放频道与零基础点赞，杜绝客户端越权注入
        req.setContentSource(PostConstants.ROLE_CREATOR.equalsIgnoreCase(actorRole)
                ? ContentSource.CREATOR.getCode()
                : ContentSource.MEMBER.getCode());
        req.setTargetAudience(List.of(TargetAudience.DISCOVER.getCode()));
        req.setBaseLikeCount(0);
        if (req.getSourceSpaceId() == null || req.getSourceSpaceId() <= 0L) {
            req.setSourceSpaceId(actorPrimarySpaceId > 0L ? actorPrimarySpaceId : null);
        }

        // 在事务外调用 account-service RPC 补全作者昵称与来源空间名
        UserInfoDTO info = accountManager.getUser(actorUserId);
        if (info != null) {
            req.setSourceAuthor(PostDomainRules.firstNonBlank(info.getNickname(), info.getUsername()));
            if ((req.getSourceSpaceId() == null || req.getSourceSpaceId() <= 0L)
                    && info.getPrimarySpaceId() != null && info.getPrimarySpaceId() > 0L) {
                req.setSourceSpaceId(info.getPrimarySpaceId());
            }
        }
        if (req.getSourceSpaceId() != null && req.getSourceSpaceId() > 0L) {
            req.setSourceSpace(accountManager.getSpaceName(req.getSourceSpaceId()));
        }

        // C 端定时发布强制要求显式 X-Idempotency-Key；立即发布/草稿保持兼容不强制
        PublishMode mode = PostDomainRules.normalizePublishMode(req.getPublishMode(), req.isDraft());
        String cleanIdemKey = idempotencyKey != null ? idempotencyKey.trim() : "";
        if (mode == PublishMode.SCHEDULED && cleanIdemKey.isEmpty()) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "定时发布模式缺少幂等键 X-Idempotency-Key");
        }

        return txHelper.execute(() -> createPostInTx(
                req,
                actorUserId,
                actorUserId,
                true,
                PostConstants.SCHEDULED_PUBLISH_MIN_DELAY_CLIENT_SEC,
                cleanIdemKey,
                requestId
        ));
    }

    /**
     * C 端编辑自有帖子（校验归属权，物理隔离运营字段）。
     */
    public void updateOwnPost(long idOrPostId, UpdateOwnPostReqDTO ownReq, long actorUserId, String actorRole) {
        AdminUpdatePostReqDTO req = postConverter.toInternalUpdateReq(ownReq != null ? ownReq : new UpdateOwnPostReqDTO());
        txHelper.executeVoid(() -> {
            PostEntity existing = requireAlivePost(idOrPostId);
            PostDomainRules.assertPostOwnership(existing, actorUserId, actorRole);
            updatePostInTx(existing, req, actorUserId, PostConstants.SCHEDULED_PUBLISH_MIN_DELAY_CLIENT_SEC, false);
        });
    }

    /**
     * C 端删除自有帖子（校验归属权）。
     */
    public void deleteOwnPost(long idOrPostId, long actorUserId, String actorRole) {
        txHelper.executeVoid(() -> {
            PostEntity existing = requireAlivePost(idOrPostId);
            PostDomainRules.assertPostOwnership(existing, actorUserId, actorRole);
            deletePostInTx(existing, actorUserId);
        });
    }

    // ==================== 管理端发帖 / 编辑 / 删除 / 上下架 ====================

    /**
     * 管理端创建帖子（外部作者与空间名 RPC 全部前置在事务外）。
     */
    public CreatePostVO createAdminPost(
            AdminCreatePostReqDTO req,
            long operatorId,
            String idempotencyKey,
            String requestId
    ) {
        AdminCreatePostReqDTO safeReq = req != null ? req : new AdminCreatePostReqDTO();
        long contributorId = safeReq.getSourceAuthorUserId() != null && safeReq.getSourceAuthorUserId() > 0L
                ? safeReq.getSourceAuthorUserId()
                : 0L;
        if (contributorId > 0L && (safeReq.getSourceAuthor() == null || safeReq.getSourceAuthor().isBlank())) {
            UserInfoDTO info = accountManager.getUser(contributorId);
            if (info != null) {
                safeReq.setSourceAuthor(PostDomainRules.firstNonBlank(info.getNickname(), info.getUsername()));
                if ((safeReq.getSourceSpaceId() == null || safeReq.getSourceSpaceId() <= 0L)
                        && info.getPrimarySpaceId() != null && info.getPrimarySpaceId() > 0L) {
                    safeReq.setSourceSpaceId(info.getPrimarySpaceId());
                }
            }
        }
        if ((safeReq.getSourceSpace() == null || safeReq.getSourceSpace().isBlank())
                && safeReq.getSourceSpaceId() != null && safeReq.getSourceSpaceId() > 0L) {
            safeReq.setSourceSpace(accountManager.getSpaceName(safeReq.getSourceSpaceId()));
        }

        return txHelper.execute(() -> createPostInTx(
                safeReq,
                operatorId,
                contributorId,
                false,
                PostConstants.SCHEDULED_PUBLISH_MIN_DELAY_ADMIN_SEC,
                idempotencyKey,
                requestId
        ));
    }

    /**
     * 管理端编辑帖子（禁止修改基础点赞数，由 {@link AdminUpdatePostReqDTO#isBaseLikeCountProvided()} 精确识别）。
     */
    public void updateAdminPost(long idOrPostId, AdminUpdatePostReqDTO req, long operatorId) {
        AdminUpdatePostReqDTO safeReq = req != null ? req : new AdminUpdatePostReqDTO();
        boolean baseLikeProvided = safeReq.isBaseLikeCountProvided() || safeReq.getBaseLikeCount() != null;
        txHelper.executeVoid(() -> {
            PostEntity existing = requireAlivePost(idOrPostId);
            updatePostInTx(existing, safeReq, operatorId, PostConstants.SCHEDULED_PUBLISH_MIN_DELAY_ADMIN_SEC, baseLikeProvided);
        });
    }

    /**
     * 管理端删除帖子。
     */
    public void deleteAdminPost(long idOrPostId, long operatorId) {
        txHelper.executeVoid(() -> {
            PostEntity existing = requireAlivePost(idOrPostId);
            deletePostInTx(existing, operatorId);
        });
    }

    /**
     * 管理端上架/立即发布帖子。
     */
    public void publishPost(long idOrPostId, long operatorId) {
        txHelper.executeVoid(() -> {
            PostEntity post = requireAlivePost(idOrPostId);
            int status = post.getStatus() != null ? post.getStatus() : PostStatus.UNPUBLISHED.getCode();
            if (status == PostStatus.PUBLISHED.getCode()) {
                return;
            }
            if (status != PostStatus.UNPUBLISHED.getCode()
                    && status != PostStatus.SCHEDULED_PENDING.getCode()
                    && status != PostStatus.SCHEDULED_FAILED.getCode()) {
                throw new BusinessException(PostErrorCode.POST_INVALID_STATUS);
            }
            long now = Instant.now().getEpochSecond();
            if (status == PostStatus.SCHEDULED_PENDING.getCode()) {
                publishTaskMapper.cancelActiveByPostId(post.getId(), now);
            }
            long publishedAt = (post.getPublishedAt() != null && post.getPublishedAt() > 0L)
                    ? post.getPublishedAt()
                    : now;
            post.setStatus((short) PostStatus.PUBLISHED.getCode());
            post.setUnpublishReason(null);
            post.setCurrentPublishTaskId(null);
            post.setPublishedAt(publishedAt);
            post.setUpdatedBy(operatorId);
            post.setUpdatedAt(now);
            postMapper.update(null, new LambdaUpdateWrapper<PostEntity>()
                    .eq(PostEntity::getId, post.getId())
                    .eq(PostEntity::getIsDeleted, false)
                    .set(PostEntity::getStatus, (short) PostStatus.PUBLISHED.getCode())
                    .set(PostEntity::getUnpublishReason, null)
                    .set(PostEntity::getCurrentPublishTaskId, null)
                    .set(PostEntity::getPublishedAt, publishedAt)
                    .set(PostEntity::getUpdatedBy, operatorId)
                    .set(PostEntity::getUpdatedAt, now));

            PostChangeEvent event = eventPublisher.buildEvent(
                    PostConstants.POST_EVENT_PUBLISH, post, null, operatorId, "", null, null);
            long postId = post.getId();
            txHelper.afterCommit(() -> {
                postCacheManager.evictPostDetail(postId);
                eventPublisher.publishWithOutboxFallback(event);
                notifyScorePostPublished(post);
            });
        });
    }

    /**
     * 管理端下架帖子（并将下架原因与 {@code reasonNote} 写入运营审计日志表，零 DDL 变更）。
     */
    public void unpublishPost(long idOrPostId, String reason, String reasonNote, long operatorId, String operatorName) {
        if (reason != null && !reason.isBlank() && !UnpublishReason.isValid(reason)) {
            throw new BusinessException(PostErrorCode.POST_UNPUBLISH_REASON_INVALID);
        }
        txHelper.executeVoid(() -> {
            PostEntity post = requireAlivePost(idOrPostId);
            long now = Instant.now().getEpochSecond();
            int oldStatus = post.getStatus() != null ? post.getStatus() : PostStatus.UNPUBLISHED.getCode();
            if (oldStatus == PostStatus.SCHEDULED_PENDING.getCode()) {
                publishTaskMapper.cancelActiveByPostId(post.getId(), now);
            }
            String cleanReason = (reason != null && !reason.isBlank()) ? reason.trim() : null;
            String cleanReasonNote = (reasonNote != null && !reasonNote.isBlank()) ? reasonNote.trim() : "";

            post.setStatus((short) PostStatus.UNPUBLISHED.getCode());
            post.setUnpublishReason(cleanReason);
            post.setCurrentPublishTaskId(null);
            post.setIsPinned(false);
            post.setPinnedAt(null);
            post.setPinnedExpireAt(null);
            post.setUpdatedBy(operatorId);
            post.setUpdatedAt(now);

            postMapper.update(null, new LambdaUpdateWrapper<PostEntity>()
                    .eq(PostEntity::getId, post.getId())
                    .eq(PostEntity::getIsDeleted, false)
                    .set(PostEntity::getStatus, (short) PostStatus.UNPUBLISHED.getCode())
                    .set(PostEntity::getUnpublishReason, cleanReason)
                    .set(PostEntity::getCurrentPublishTaskId, null)
                    .set(PostEntity::getIsPinned, false)
                    .set(PostEntity::getPinnedAt, null)
                    .set(PostEntity::getPinnedExpireAt, null)
                    .set(PostEntity::getUpdatedBy, operatorId)
                    .set(PostEntity::getUpdatedAt, now));

            scenePinMapper.delete(new LambdaQueryWrapper<PostScenePinEntity>()
                    .eq(PostScenePinEntity::getPostRecordId, post.getId()));

            // 记录运营下架审计日志（含 reason 与 reasonNote，零 DDL 复用 tbl_community_comment_admin_logs）
            recordUnpublishAuditLog(post, oldStatus, cleanReason, cleanReasonNote, operatorId, operatorName);

            PostChangeEvent event = eventPublisher.buildEvent(
                    PostConstants.POST_EVENT_UNPUBLISH, post, null, operatorId, "", null, null);
            long postId = post.getId();
            txHelper.afterCommit(() -> {
                postCacheManager.evictPostDetail(postId);
                eventPublisher.publishWithOutboxFallback(event);
                notifyScorePostRemoved(postId);
            });
        });
    }

    // ==================== 事务内核心实现 ====================

    private CreatePostVO createPostInTx(
            AdminCreatePostReqDTO req,
            long operatorId,
            long contributorUserId,
            boolean allowSelfAnonymous,
            long minScheduleDelaySec,
            String idempotencyKey,
            String requestId
    ) {
        // 1. 线索转帖幂等重放
        if (req.getSourceClueId() != null) {
            if (req.getSourceClueId() <= 0L) {
                throw new BusinessException(PostErrorCode.PARAM_INVALID, "source_clue_id 必须为正整数");
            }
            Long linkedPostId = clueService.findLinkedPostId(req.getSourceClueId());
            if (linkedPostId != null && linkedPostId > 0L) {
                PostEntity existing = postMapper.findByIdOrPostId(linkedPostId);
                long bizPostId = existing != null && existing.getPostId() != null ? existing.getPostId() : linkedPostId;
                return CreatePostVO.of(linkedPostId, bizPostId, false);
            }
        }

        PublishMode publishMode = PostDomainRules.normalizePublishMode(req.getPublishMode(), req.isDraft());
        boolean isScheduled = publishMode == PublishMode.SCHEDULED;
        boolean isDraft = publishMode == PublishMode.DRAFT;
        long now = Instant.now().getEpochSecond();

        String reqHash = "";
        String cleanIdemKey = idempotencyKey != null ? idempotencyKey.trim() : "";
        if (isScheduled) {
            if (cleanIdemKey.isEmpty()) {
                throw new BusinessException(PostErrorCode.PARAM_INVALID, "定时发布模式缺少幂等键 X-Idempotency-Key");
            }
            reqHash = PostDomainRules.computeScheduledRequestHash(
                    operatorId, req.getTitle(), req.getContent(), req.getPostType(), req.getTargetAudience(), req.getScheduledAt());
            PostPublishTaskEntity existingTask = publishTaskMapper.selectOne(
                    new LambdaQueryWrapper<PostPublishTaskEntity>()
                            .eq(PostPublishTaskEntity::getIdempotencyKey, cleanIdemKey)
                            .last("LIMIT 1")
            );
            if (existingTask != null) {
                if (!reqHash.equals(existingTask.getRequestHash())) {
                    throw new BusinessException(PostErrorCode.POST_SCHEDULE_CONFLICT);
                }
                PostEntity p = postMapper.findByIdOrPostId(existingTask.getPostId());
                long bizPostId = p != null && p.getPostId() != null ? p.getPostId() : existingTask.getPostId();
                return CreatePostVO.of(existingTask.getPostId(), bizPostId, false);
            }
            PostDomainRules.validatePublishSchedule(publishMode, req.getScheduledAt(), now, minScheduleDelaySec);
        }

        // 2. 字段与业务规则校验
        int postType = req.getPostType() == 0 ? PostType.IMAGE.getCode() : req.getPostType();
        if (!PostType.isValid(postType)) {
            throw new BusinessException(PostErrorCode.POST_TYPE_INVALID);
        }
        int contentSource = req.getContentSource() == 0 ? ContentSource.OFFICIAL.getCode() : req.getContentSource();
        if (!ContentSource.isValid(contentSource)) {
            throw new BusinessException(PostErrorCode.POST_CONTENT_SOURCE_INVALID);
        }
        List<Integer> targetAudience = (req.getTargetAudience() != null && !req.getTargetAudience().isEmpty())
                ? req.getTargetAudience()
                : List.of(TargetAudience.DISCOVER.getCode());
        if (!TargetAudience.isValidPostAudienceList(targetAudience)) {
            throw new BusinessException(PostErrorCode.POST_TARGET_AUDIENCE_INVALID);
        }
        List<MediaItem> media = PostDomainRules.mergeMedia(req.getMedia(), req.getImageUrls());
        PostDomainRules.validateFieldLengths(req.getTitle(), req.getContent(), req.getSummary());
        PostDomainRules.validateBaseLikeCount(req.getBaseLikeCount());
        PostDomainRules.validateCoverBackgroundColor(req.getCoverBackgroundColor());
        PostDomainRules.validateMedia(media);
        PostDomainRules.validatePostTypeFields(postType, media, req.getVideoUrl(), req.getCoverUrl(), req.getCoverImageUrl());
        tagService.validatePostTagIds(req.getTagIds());

        // 3. 构造帖子实体并生成分布式业务 post_id
        long bizPostId = idGenerator.nextId(PostConstants.BIZ_TAG_POST);
        short initialStatus;
        Long publishedAt = null;
        if (isScheduled) {
            initialStatus = (short) PostStatus.SCHEDULED_PENDING.getCode();
        } else if (isDraft) {
            initialStatus = (short) PostStatus.UNPUBLISHED.getCode();
        } else {
            initialStatus = (short) PostStatus.PUBLISHED.getCode();
            publishedAt = now;
        }

        int coverType = req.getCoverType() > 0
                ? req.getCoverType()
                : (postType == PostType.TEXT.getCode() ? PostConstants.COVER_TYPE_TEXT
                : (postType == PostType.VIDEO.getCode() ? PostConstants.COVER_TYPE_VIDEO : PostConstants.COVER_TYPE_IMAGE));
        int coverRatio = (req.getCoverRatio() == PostConstants.COVER_RATIO_3_TO_4)
                ? PostConstants.COVER_RATIO_3_TO_4
                : PostConstants.COVER_RATIO_4_TO_3;

        String effectiveCoverUrl = PostDomainRules.firstNonBlank(
                req.getCoverUrl(),
                req.getCoverImageUrl(),
                !media.isEmpty() ? media.getFirst().getUrl() : ""
        );
        String effectiveCoverImageUrl = PostDomainRules.firstNonBlank(req.getCoverImageUrl(), effectiveCoverUrl);

        PostEntity entity = new PostEntity();
        entity.setPostId(bizPostId);
        entity.setTitle(req.getTitle() != null ? req.getTitle().trim() : "");
        entity.setCoverType((short) coverType);
        entity.setCoverImageUrl(effectiveCoverImageUrl.isEmpty() ? null : effectiveCoverImageUrl);
        entity.setCoverThumbnail(req.getCoverThumbnail() != null && !req.getCoverThumbnail().isBlank()
                ? req.getCoverThumbnail().trim() : null);
        entity.setCoverRatio((short) coverRatio);
        entity.setCoverTemplateId(req.getCoverTemplateId() != null && !req.getCoverTemplateId().isBlank()
                ? req.getCoverTemplateId().trim() : null);
        entity.setCoverBackgroundColor(req.getCoverBackgroundColor() != null && !req.getCoverBackgroundColor().isBlank()
                ? req.getCoverBackgroundColor().trim() : null);
        entity.setCoverText(req.getCoverText() != null ? req.getCoverText() : "");
        entity.setSummary(req.getSummary());
        entity.setContent(req.getContent() != null ? req.getContent() : "");
        entity.setContentSource((short) contentSource);
        entity.setTargetAudience(PostDomainRules.normalizeTargetAudience(targetAudience));
        entity.setSourceSpaceId(req.getSourceSpaceId() != null && req.getSourceSpaceId() > 0L ? req.getSourceSpaceId() : null);
        entity.setSourceSpace(req.getSourceSpace());
        entity.setSourceAuthor(req.getSourceAuthor());
        entity.setContributorUserId(contributorUserId > 0L ? contributorUserId : null);
        entity.setBaseLikeCount(req.getBaseLikeCount());
        entity.setRealLikeCount(0);
        entity.setDisplayLikeCount(req.getBaseLikeCount());
        entity.setStatus(initialStatus);
        entity.setIsDeleted(false);
        entity.setIsPinned(false);
        entity.setMedia(media);
        entity.setPostType((long) postType);
        entity.setVideoUrl(postType == PostType.VIDEO.getCode() ? req.getVideoUrl() : null);
        entity.setVideoVid(postType == PostType.VIDEO.getCode() && req.getVideoVid() != null ? req.getVideoVid() : "");
        entity.setCoverUrl(effectiveCoverUrl.isEmpty() ? null : effectiveCoverUrl);
        entity.setTemplateGroupId(req.getTemplateGroupId() != null && req.getTemplateGroupId() > 0L ? req.getTemplateGroupId() : null);
        entity.setTemplateItemId(req.getTemplateItemId() != null && req.getTemplateItemId() > 0L ? req.getTemplateItemId() : null);
        entity.setWeight(0);
        entity.setCommentsEnabled(req.getCommentsEnabled() == null || req.getCommentsEnabled());
        boolean anon = Boolean.TRUE.equals(req.getAnonymousEnabled());
        entity.setAnonymousEnabled(anon);
        entity.setAnonymousEligible(allowSelfAnonymous || anon);
        entity.setIsFeatured(false);
        entity.setCreatedBy(operatorId > 0L ? operatorId : 1L);
        entity.setUpdatedBy(operatorId > 0L ? operatorId : 1L);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setPublishedAt(publishedAt);

        postMapper.insert(entity);
        long recordId = entity.getId();

        // 4. 关联标签与初始化统计行
        if (req.getTagIds() != null && !req.getTagIds().isEmpty()) {
            List<Long> distinctTags = req.getTagIds().stream().filter(id -> id != null && id > 0L).distinct().toList();
            if (!distinctTags.isEmpty()) {
                tagRelMapper.batchInsert(recordId, distinctTags, now);
            }
        }
        statisticsMapper.initZeroIfMissing(recordId, now);

        // 5. 定时发布任务写入并更新 current_publish_task_id
        Long taskId = null;
        Integer generation = null;
        if (isScheduled) {
            PostPublishTaskEntity task = new PostPublishTaskEntity();
            task.setPostId(recordId);
            task.setGeneration(1);
            task.setStatus((short) PublishTaskStatus.PENDING.getCode());
            task.setScheduledAt(req.getScheduledAt());
            task.setNextAttemptAt(req.getScheduledAt());
            task.setAttemptCount(0);
            task.setLeaseOwner("");
            task.setFailureCode("");
            task.setFailureReason("");
            task.setIdempotencyKey(cleanIdemKey);
            task.setRequestHash(reqHash);
            task.setRequestId(requestId != null ? requestId : "");
            task.setCreatedBy(operatorId > 0L ? operatorId : 1L);
            task.setCreatedAt(now);
            task.setUpdatedAt(now);
            publishTaskMapper.insert(task);
            taskId = task.getId();
            generation = 1;
            postMapper.updateCurrentPublishTaskId(recordId, taskId, now);
            entity.setCurrentPublishTaskId(taskId);
        }

        // 6. 线索回链
        if (req.getSourceClueId() != null && req.getSourceClueId() > 0L) {
            clueService.bindLinkedPostIfAbsent(req.getSourceClueId(), recordId);
        }

        // 7. 立即发布态在事务提交后推送 Kafka 事件与积分对账
        if (initialStatus == PostStatus.PUBLISHED.getCode()) {
            PostChangeEvent event = eventPublisher.buildEvent(
                    PostConstants.POST_EVENT_CREATE, entity, null, operatorId, requestId, taskId, generation);
            txHelper.afterCommit(() -> {
                eventPublisher.publishWithOutboxFallback(event);
                notifyScorePostPublished(entity);
            });
        }
        return CreatePostVO.of(recordId, bizPostId, true);
    }

    private void updatePostInTx(
            PostEntity existing,
            AdminUpdatePostReqDTO req,
            long operatorId,
            long minScheduleDelaySec,
            boolean baseLikeProvided
    ) {
        if (baseLikeProvided || req.getBaseLikeCount() != null) {
            throw new BusinessException(PostErrorCode.POST_BASE_LIKE_IMMUTABLE);
        }
        if (existing.getStatus() != null && existing.getStatus() == PostStatus.SCHEDULED_FAILED.getCode()) {
            throw new BusinessException(PostErrorCode.POST_SCHEDULED_NOT_EDITABLE);
        }

        List<Integer> oldAudience = PostDomainRules.normalizeTargetAudience(existing.getTargetAudience());
        long now = Instant.now().getEpochSecond();

        String nextTitle = req.getTitle() != null ? req.getTitle().trim() : existing.getTitle();
        String nextContent = req.getContent() != null ? req.getContent() : existing.getContent();
        String nextSummary = req.getSummary() != null ? req.getSummary() : existing.getSummary();
        PostDomainRules.validateFieldLengths(nextTitle, nextContent, nextSummary);

        LambdaUpdateWrapper<PostEntity> updateWrapper = new LambdaUpdateWrapper<PostEntity>()
                .eq(PostEntity::getId, existing.getId())
                .eq(PostEntity::getIsDeleted, false);

        if (req.getCoverBackgroundColor() != null) {
            PostDomainRules.validateCoverBackgroundColor(req.getCoverBackgroundColor());
            String trimmedColor = req.getCoverBackgroundColor().trim();
            String resolvedColor = trimmedColor.isEmpty() ? null : trimmedColor;
            existing.setCoverBackgroundColor(resolvedColor);
            updateWrapper.set(PostEntity::getCoverBackgroundColor, resolvedColor);
        }
        if (req.getContentSource() != null) {
            if (!ContentSource.isValid(req.getContentSource())) {
                throw new BusinessException(PostErrorCode.POST_CONTENT_SOURCE_INVALID);
            }
            short nextContentSource = req.getContentSource().shortValue();
            existing.setContentSource(nextContentSource);
            updateWrapper.set(PostEntity::getContentSource, nextContentSource);
        }
        if (req.getTargetAudience() != null) {
            if (!TargetAudience.isValidPostAudienceList(req.getTargetAudience())) {
                throw new BusinessException(PostErrorCode.POST_TARGET_AUDIENCE_INVALID);
            }
            List<Integer> normalizedAudience = PostDomainRules.normalizeTargetAudience(req.getTargetAudience());
            existing.setTargetAudience(normalizedAudience);
            updateWrapper.set(
                    PostEntity::getTargetAudience,
                    normalizedAudience,
                    "typeHandler=" + SmallIntArrayTypeHandler.class.getName()
            );
        }

        int nextPostType = req.getPostType() != null
                ? req.getPostType()
                : (existing.getPostType() != null ? existing.getPostType().intValue() : PostType.IMAGE.getCode());
        boolean mediaProvided = req.getMedia() != null || req.getImageUrls() != null;
        List<MediaItem> nextMedia = existing.getMedia();
        if (mediaProvided) {
            nextMedia = PostDomainRules.mergeMedia(req.getMedia(), req.getImageUrls());
        }
        String nextVideoUrl = req.getVideoUrl() != null ? req.getVideoUrl() : existing.getVideoUrl();
        String nextCoverUrl = req.getCoverUrl() != null ? req.getCoverUrl() : existing.getCoverUrl();
        String nextCoverImageUrl = req.getCoverImageUrl() != null ? req.getCoverImageUrl() : existing.getCoverImageUrl();

        PostDomainRules.validateMedia(nextMedia);
        PostDomainRules.validatePostTypeFields(nextPostType, nextMedia, nextVideoUrl, nextCoverUrl, nextCoverImageUrl);

        String resolvedVideoUrl = nextPostType == PostType.VIDEO.getCode() ? nextVideoUrl : null;
        existing.setTitle(nextTitle);
        existing.setContent(nextContent);
        existing.setSummary(nextSummary);
        existing.setPostType((long) nextPostType);
        existing.setMedia(nextMedia);
        existing.setVideoUrl(resolvedVideoUrl);
        updateWrapper
                .set(PostEntity::getTitle, nextTitle)
                .set(PostEntity::getContent, nextContent)
                .set(PostEntity::getSummary, nextSummary)
                .set(PostEntity::getPostType, (long) nextPostType)
                .set(PostEntity::getVideoUrl, resolvedVideoUrl)
                .set(PostEntity::getCoverUrl, nextCoverUrl)
                .set(PostEntity::getCoverImageUrl, nextCoverImageUrl);
        if (mediaProvided) {
            updateWrapper.set(
                    PostEntity::getMedia,
                    nextMedia,
                    "typeHandler=" + MediaListJsonbTypeHandler.class.getName()
            );
        }
        if (req.getVideoVid() != null) {
            String resolvedVideoVid = nextPostType == PostType.VIDEO.getCode() ? req.getVideoVid() : "";
            existing.setVideoVid(resolvedVideoVid);
            updateWrapper.set(PostEntity::getVideoVid, resolvedVideoVid);
        } else if (nextPostType != PostType.VIDEO.getCode()) {
            existing.setVideoVid("");
            updateWrapper.set(PostEntity::getVideoVid, "");
        }
        existing.setCoverUrl(nextCoverUrl);
        existing.setCoverImageUrl(nextCoverImageUrl);
        if (req.getCoverType() != null) {
            existing.setCoverType(req.getCoverType().shortValue());
            updateWrapper.set(PostEntity::getCoverType, req.getCoverType().shortValue());
        }
        if (req.getCoverThumbnail() != null) {
            existing.setCoverThumbnail(req.getCoverThumbnail());
            updateWrapper.set(PostEntity::getCoverThumbnail, req.getCoverThumbnail());
        }
        if (req.getCoverRatio() != null) {
            existing.setCoverRatio(req.getCoverRatio().shortValue());
            updateWrapper.set(PostEntity::getCoverRatio, req.getCoverRatio().shortValue());
        }
        if (req.getCoverTemplateId() != null) {
            existing.setCoverTemplateId(req.getCoverTemplateId());
            updateWrapper.set(PostEntity::getCoverTemplateId, req.getCoverTemplateId());
        }
        if (req.getCoverText() != null) {
            existing.setCoverText(req.getCoverText());
            updateWrapper.set(PostEntity::getCoverText, req.getCoverText());
        }
        if (req.getSourceSpaceId() != null) {
            Long resolvedSpaceId = req.getSourceSpaceId() > 0L ? req.getSourceSpaceId() : null;
            existing.setSourceSpaceId(resolvedSpaceId);
            updateWrapper.set(PostEntity::getSourceSpaceId, resolvedSpaceId);
        }
        if (req.getSourceSpace() != null) {
            existing.setSourceSpace(req.getSourceSpace());
            updateWrapper.set(PostEntity::getSourceSpace, req.getSourceSpace());
        }
        if (req.getSourceAuthor() != null) {
            existing.setSourceAuthor(req.getSourceAuthor());
            updateWrapper.set(PostEntity::getSourceAuthor, req.getSourceAuthor());
        }
        if (req.getSourceAuthorUserId() != null && req.getSourceAuthorUserId() > 0L) {
            existing.setContributorUserId(req.getSourceAuthorUserId());
            updateWrapper.set(PostEntity::getContributorUserId, req.getSourceAuthorUserId());
        }
        if (req.getCommentsEnabled() != null) {
            existing.setCommentsEnabled(req.getCommentsEnabled());
            updateWrapper.set(PostEntity::getCommentsEnabled, req.getCommentsEnabled());
        }
        if (req.getAnonymousEnabled() != null) {
            existing.setAnonymousEnabled(req.getAnonymousEnabled());
            updateWrapper.set(PostEntity::getAnonymousEnabled, req.getAnonymousEnabled());
        }
        if (req.getTemplateGroupId() != null) {
            Long resolvedGroupId = req.getTemplateGroupId() > 0L ? req.getTemplateGroupId() : null;
            existing.setTemplateGroupId(resolvedGroupId);
            updateWrapper.set(PostEntity::getTemplateGroupId, resolvedGroupId);
        }
        if (req.getTemplateItemId() != null) {
            Long resolvedItemId = req.getTemplateItemId() > 0L ? req.getTemplateItemId() : null;
            existing.setTemplateItemId(resolvedItemId);
            updateWrapper.set(PostEntity::getTemplateItemId, resolvedItemId);
        }

        // 处理定时重设或改立即发布
        if (req.getPublishMode() != null && !req.getPublishMode().isBlank()) {
            PublishMode mode = PostDomainRules.normalizePublishMode(req.getPublishMode(), false);
            if (mode == PublishMode.SCHEDULED) {
                if (existing.getStatus() != null && existing.getStatus() == PostStatus.PUBLISHED.getCode()) {
                    throw new BusinessException(PostErrorCode.POST_SCHEDULE_NOT_ALLOWED);
                }
                long schedAt = req.getScheduledAt() != null ? req.getScheduledAt() : 0L;
                PostDomainRules.validatePublishSchedule(mode, schedAt, now, minScheduleDelaySec);
                publishTaskMapper.cancelActiveByPostId(existing.getId(), now);
                int nextGen = publishTaskMapper.nextGeneration(existing.getId());
                PostPublishTaskEntity task = new PostPublishTaskEntity();
                task.setPostId(existing.getId());
                task.setGeneration(nextGen);
                task.setStatus((short) PublishTaskStatus.PENDING.getCode());
                task.setScheduledAt(schedAt);
                task.setNextAttemptAt(schedAt);
                task.setAttemptCount(0);
                task.setLeaseOwner("");
                task.setFailureCode("");
                task.setFailureReason("");
                task.setIdempotencyKey("resched-" + existing.getId() + "-" + nextGen + "-" + UUID.randomUUID());
                task.setRequestHash(PostDomainRules.computeScheduledRequestHash(
                        operatorId, nextTitle, nextContent, nextPostType,
                        PostDomainRules.normalizeTargetAudience(existing.getTargetAudience()), schedAt));
                task.setRequestId("");
                task.setCreatedBy(operatorId > 0L ? operatorId : 1L);
                task.setCreatedAt(now);
                task.setUpdatedAt(now);
                publishTaskMapper.insert(task);
                existing.setStatus((short) PostStatus.SCHEDULED_PENDING.getCode());
                existing.setCurrentPublishTaskId(task.getId());
                updateWrapper
                        .set(PostEntity::getStatus, (short) PostStatus.SCHEDULED_PENDING.getCode())
                        .set(PostEntity::getCurrentPublishTaskId, task.getId());
            } else if (mode == PublishMode.IMMEDIATE
                    && existing.getStatus() != null && existing.getStatus() != PostStatus.PUBLISHED.getCode()) {
                publishTaskMapper.cancelActiveByPostId(existing.getId(), now);
                existing.setStatus((short) PostStatus.PUBLISHED.getCode());
                existing.setCurrentPublishTaskId(null);
                existing.setUnpublishReason(null);
                updateWrapper
                        .set(PostEntity::getStatus, (short) PostStatus.PUBLISHED.getCode())
                        .set(PostEntity::getCurrentPublishTaskId, null)
                        .set(PostEntity::getUnpublishReason, null);
                if (existing.getPublishedAt() == null || existing.getPublishedAt() <= 0L) {
                    existing.setPublishedAt(now);
                    updateWrapper.set(PostEntity::getPublishedAt, now);
                }
            }
        }

        // 更新标签关系
        if (req.getTagIds() != null) {
            tagService.validatePostTagIds(req.getTagIds());
            tagRelMapper.delete(new LambdaQueryWrapper<PostTagRelationEntity>()
                    .eq(PostTagRelationEntity::getPostId, existing.getId()));
            List<Long> distinctTags = req.getTagIds().stream().filter(id -> id != null && id > 0L).distinct().toList();
            if (!distinctTags.isEmpty()) {
                tagRelMapper.batchInsert(existing.getId(), distinctTags, now);
            }
        }

        existing.setUpdatedBy(operatorId);
        existing.setUpdatedAt(now);
        updateWrapper
                .set(PostEntity::getUpdatedBy, operatorId)
                .set(PostEntity::getUpdatedAt, now);
        postMapper.update(null, updateWrapper);

        List<Integer> newAudience = PostDomainRules.normalizeTargetAudience(existing.getTargetAudience());
        PostChangeEvent event = null;
        if (existing.getStatus() != null && existing.getStatus() == PostStatus.PUBLISHED.getCode()) {
            String eventType = !new HashSet<>(oldAudience).equals(new HashSet<>(newAudience))
                    ? PostConstants.POST_EVENT_AUDIENCE_EXCHANGE
                    : PostConstants.POST_EVENT_UPDATE;
            event = eventPublisher.buildEvent(eventType, existing, oldAudience, operatorId, "", null, null);
        }
        final PostChangeEvent finalEvent = event;
        long postId = existing.getId();
        txHelper.afterCommit(() -> {
            postCacheManager.evictPostDetail(postId);
            if (finalEvent != null) {
                eventPublisher.publishWithOutboxFallback(finalEvent);
            }
        });
    }

    private void deletePostInTx(PostEntity existing, long operatorId) {
        long now = Instant.now().getEpochSecond();
        publishTaskMapper.cancelActiveByPostId(existing.getId(), now);
        scenePinMapper.delete(new LambdaQueryWrapper<PostScenePinEntity>()
                .eq(PostScenePinEntity::getPostRecordId, existing.getId()));
        postMapper.softDelete(existing.getId(), operatorId, now);
        existing.setIsDeleted(true);
        existing.setIsPinned(false);

        PostChangeEvent event = eventPublisher.buildEvent(
                PostConstants.POST_EVENT_DELETE, existing, null, operatorId, "", null, null);
        long postId = existing.getId();
        txHelper.afterCommit(() -> {
            postCacheManager.evictPostDetail(postId);
            eventPublisher.publishWithOutboxFallback(event);
            notifyScorePostRemoved(postId);
        });
    }

    private void recordUnpublishAuditLog(
            PostEntity post,
            int oldStatus,
            String cleanReason,
            String cleanReasonNote,
            long operatorId,
            String operatorName
    ) {
        if (postAdminLogMapper == null) {
            return;
        }
        String scene = resolvePrimaryScene(post);
        Map<String, Object> beforeMap = new LinkedHashMap<>();
        beforeMap.put("status", oldStatus);
        Map<String, Object> afterMap = new LinkedHashMap<>();
        afterMap.put("status", PostStatus.UNPUBLISHED.getCode());
        afterMap.put("reason", cleanReason != null ? cleanReason : "");
        afterMap.put("reason_note", cleanReasonNote != null ? cleanReasonNote : "");

        LocalDateTime nowDt = LocalDateTime.now(PostConstants.SHANGHAI_ZONE);
        PostAdminLogEntity logEntity = PostAdminLogEntity.builder()
                .scene(scene)
                .scope("post")
                .action("unpublish")
                .postId(post.getId())
                .operatorId(operatorId)
                .operatorName(operatorName != null ? operatorName : "")
                .clientRequestId(UUID.randomUUID().toString())
                .beforeState(toJsonSafely(beforeMap))
                .afterState(toJsonSafely(afterMap))
                .createdAt(nowDt)
                .updatedAt(nowDt)
                .build();
        postAdminLogMapper.insertPostAdminLog(logEntity);
    }

    private static String resolvePrimaryScene(PostEntity post) {
        List<Integer> audiences = post.getTargetAudience();
        if (audiences != null && audiences.contains(TargetAudience.FEATURED.getCode())
                && !audiences.contains(TargetAudience.DISCOVER.getCode())) {
            return PostConstants.SCENE_FEATURED;
        }
        return PostConstants.SCENE_DISCOVER;
    }

    private String toJsonSafely(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            log.warn("序列化运营审计日志载荷失败: {}", ex.getMessage());
            return "{}";
        }
    }

    private PostEntity requireAlivePost(long idOrPostId) {
        if (idOrPostId <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "帖子 ID 必须为正整数");
        }
        PostEntity entity = postMapper.findByIdOrPostId(idOrPostId);
        if (entity == null) {
            throw new BusinessException(PostErrorCode.POST_NOT_FOUND);
        }
        if (Boolean.TRUE.equals(entity.getIsDeleted())) {
            throw new BusinessException(PostErrorCode.POST_ALREADY_DELETED);
        }
        return entity;
    }

    private void notifyScorePostPublished(PostEntity post) {
        ScoreReconcileHook hook = scoreHookProvider != null ? scoreHookProvider.getIfAvailable() : null;
        if (hook == null) {
            return;
        }
        try {
            long userId = PostDomainRules.resolveOwnerUserId(post);
            long spaceId = post.getSourceSpaceId() != null ? post.getSourceSpaceId() : 0L;
            long pubSec = post.getPublishedAt() != null && post.getPublishedAt() > 0L
                    ? post.getPublishedAt()
                    : Instant.now().getEpochSecond();
            OffsetDateTime pubAt = Instant.ofEpochSecond(pubSec).atZone(PostConstants.SHANGHAI_ZONE).toOffsetDateTime();
            hook.onPostPublished(post.getId(), userId, spaceId, pubAt);
        } catch (Exception ex) {
            log.warn("触发帖子发布积分对账失败 postId={}: {}", post.getId(), ex.getMessage());
        }
    }

    private void notifyScorePostRemoved(long postId) {
        ScoreReconcileHook hook = scoreHookProvider != null ? scoreHookProvider.getIfAvailable() : null;
        if (hook == null) {
            return;
        }
        try {
            hook.onPostRemoved(postId, FlexibleTimeParser.nowShanghai());
        } catch (Exception ex) {
            log.warn("触发帖子移除积分对账失败 postId={}: {}", postId, ex.getMessage());
        }
    }
}
