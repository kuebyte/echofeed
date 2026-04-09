package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.common.FlexibleTimeParser;
import com.echofeed.post.common.PublicPostBatchReader;
import com.echofeed.post.common.SqlLikeUtils;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.converter.PostConverter;
import com.echofeed.post.dto.post.AdminPostListReqDTO;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostIdRow;
import com.echofeed.post.entity.PostPublishTaskEntity;
import com.echofeed.post.entity.PostScenePinEntity;
import com.echofeed.post.entity.PostStatisticsEntity;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.manager.PostCacheManager;
import com.echofeed.post.manager.PostMetricsManager;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.mapper.PostMapper;
import com.echofeed.post.mapper.PostPublishTaskMapper;
import com.echofeed.post.mapper.PostScenePinMapper;
import com.echofeed.post.vo.common.PageListVO;
import com.echofeed.post.vo.post.PostDetailVO;
import com.echofeed.post.vo.post.PostIdItemVO;
import com.echofeed.post.vo.post.PostStatsVO;
import com.echofeed.post.vo.post.PostSummaryVO;
import com.echofeed.post.vo.tag.TagVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 帖子读路径查询服务（C 端单帖/批查详情、管理端分页列表与详情、统计查询、全量已发布 ID 兜底），
 * 同时实现 {@link PublicPostBatchReader} 供贡献榜查询模块复用。
 */
@Service
public class PostQueryService implements PublicPostBatchReader {

    private final PostMapper postMapper;
    private final PostScenePinMapper scenePinMapper;
    private final PostPublishTaskMapper publishTaskMapper;
    private final TagService tagService;
    private final PostLikeService postLikeService;
    private final PostCacheManager postCacheManager;
    private final PostMetricsManager postMetricsManager;
    private final AccountManager accountManager;
    private final PostConverter postConverter;

    @Autowired
    public PostQueryService(
            PostMapper postMapper,
            PostScenePinMapper scenePinMapper,
            PostPublishTaskMapper publishTaskMapper,
            TagService tagService,
            PostLikeService postLikeService,
            PostCacheManager postCacheManager,
            PostMetricsManager postMetricsManager,
            AccountManager accountManager,
            PostConverter postConverter
    ) {
        this.postMapper = postMapper;
        this.scenePinMapper = scenePinMapper;
        this.publishTaskMapper = publishTaskMapper;
        this.tagService = tagService;
        this.postLikeService = postLikeService;
        this.postCacheManager = postCacheManager;
        this.postMetricsManager = postMetricsManager;
        this.accountManager = accountManager;
        this.postConverter = postConverter;
    }

    /**
     * 供单元测试简化构造。
     */
    public PostQueryService(
            PostMapper postMapper,
            PostScenePinMapper scenePinMapper,
            PostPublishTaskMapper publishTaskMapper,
            TagService tagService,
            PostLikeService postLikeService,
            PostCacheManager postCacheManager,
            PostMetricsManager postMetricsManager,
            AccountManager accountManager
    ) {
        this(postMapper, scenePinMapper, publishTaskMapper, tagService, postLikeService,
                postCacheManager, postMetricsManager, accountManager, PostConverter.INSTANCE);
    }

    /**
     * C 端公开查询帖子详情（支持物理 id 或业务 post_id，匿名帖脱敏并按真实登录态计算 {@code isSelf}）。
     */
    public PostDetailVO getPublicPostDetail(long idOrPostId, long likeViewerUserId, long verifiedViewerUserId) {
        if (idOrPostId <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "帖子 ID 必须为正整数");
        }
        PostEntity entity = postMapper.findByIdOrPostId(idOrPostId);
        if (entity == null || Boolean.TRUE.equals(entity.getIsDeleted())) {
            throw new BusinessException(PostErrorCode.POST_NOT_FOUND);
        }
        boolean isOwner = verifiedViewerUserId > 0L && PostDomainRules.resolveOwnerUserId(entity) == verifiedViewerUserId;
        if ((entity.getStatus() == null || entity.getStatus() != PostStatus.PUBLISHED.getCode()) && !isOwner) {
            throw new BusinessException(PostErrorCode.POST_NOT_FOUND);
        }

        PostDetailVO vo = assembleDetailVO(entity, true);
        if (likeViewerUserId > 0L) {
            vo.setLiked(postLikeService.isUserLiked(likeViewerUserId, entity.getId()));
        } else {
            vo.setLiked(false);
        }
        PostDomainRules.applyPublicAuthorAndAnonymousProjection(vo, entity, verifiedViewerUserId);
        return vo;
    }

    /**
     * 管理端查询帖子完整详情（保留真实作者与定时任务失败诊断信息）。
     */
    public PostDetailVO getAdminPostDetail(long idOrPostId) {
        PostEntity entity = requireAlivePost(idOrPostId);
        PostDetailVO vo = assembleDetailVO(entity, false);
        PostPublishTaskEntity latestTask = publishTaskMapper.selectOne(
                new LambdaQueryWrapper<PostPublishTaskEntity>()
                        .eq(PostPublishTaskEntity::getPostId, entity.getId())
                        .orderByDesc(PostPublishTaskEntity::getGeneration, PostPublishTaskEntity::getId)
                        .last("LIMIT 1")
        );
        attachScheduleInfo(vo, latestTask);
        return vo;
    }

    /**
     * 管理端分页列表检索（SQL 侧自动转义 {@code ILIKE ESCAPE '\'}，配合 MyBatis-Plus PG 分页拦截器）。
     */
    public PageListVO<PostSummaryVO> listAdminPosts(AdminPostListReqDTO req) {
        int page = (req != null && req.getPage() > 0) ? req.getPage() : 1;
        int pageSize = (req != null && req.getPageSize() > 0)
                ? Math.min(req.getPageSize(), PostConstants.LIST_PAGE_SIZE_MAX)
                : 20;
        String scene = req != null ? PostDomainRules.normalizeScene(req.getScene()) : "";
        String escapedKeyword = req != null ? SqlLikeUtils.escapeLike(req.getKeyword()) : null;
        Integer status = req != null ? req.getStatus() : null;
        Integer contentSource = req != null ? req.getContentSource() : null;
        Integer postType = req != null ? req.getPostType() : null;
        List<Integer> targetAudience = req != null ? req.getTargetAudience() : null;
        Boolean commentsEnabled = req != null ? req.getCommentsEnabled() : null;
        Long tagId = req != null ? req.getTagId() : null;
        Boolean isPinned = req != null ? req.getIsPinned() : null;
        Boolean isFeatured = req != null ? req.getIsFeatured() : null;
        Long startSec = parseTimeOrNull(req != null ? req.getStartTime() : null, false);
        Long endSec = parseTimeOrNull(req != null ? req.getEndTime() : null, true);
        long now = Instant.now().getEpochSecond();

        IPage<PostEntity> pageResult = postMapper.selectAdminPage(
                new Page<>(page, pageSize),
                scene, escapedKeyword, status, contentSource, postType, targetAudience,
                commentsEnabled, tagId, isPinned, isFeatured, startSec, endSec, now
        );
        if (pageResult == null || pageResult.getTotal() == 0L) {
            return PageListVO.empty();
        }
        List<PostEntity> rows = pageResult.getRecords();
        if (rows == null || rows.isEmpty()) {
            return PageListVO.of(List.of(), pageResult.getTotal());
        }

        List<Long> postIds = rows.stream().map(PostEntity::getId).toList();
        Map<Long, List<TagVO>> tagsMap = tagService.batchGetTagsByPostIds(postIds);
        Map<Long, PostPublishTaskEntity> taskMap = new HashMap<>();
        List<PostPublishTaskEntity> latestTasks = publishTaskMapper.findLatestByPostIds(postIds);
        if (latestTasks != null) {
            for (PostPublishTaskEntity t : latestTasks) {
                if (t != null && t.getPostId() != null) {
                    taskMap.put(t.getPostId(), t);
                }
            }
        }
        Map<Long, PostScenePinEntity> scenePinMap = new HashMap<>();
        if (!scene.isEmpty()) {
            List<PostScenePinEntity> scenePins = scenePinMapper.findActiveBySceneAndPosts(scene, postIds, now);
            if (scenePins != null) {
                for (PostScenePinEntity sp : scenePins) {
                    if (sp != null && sp.getPostRecordId() != null) {
                        scenePinMap.put(sp.getPostRecordId(), sp);
                    }
                }
            }
        }

        List<PostSummaryVO> list = new ArrayList<>(rows.size());
        for (PostEntity p : rows) {
            list.add(toSummaryVO(p, tagsMap.getOrDefault(p.getId(), List.of()), taskMap.get(p.getId()), scenePinMap.get(p.getId()), now));
        }
        return PageListVO.of(list, pageResult.getTotal());
    }

    /**
     * 管理端单帖统计查询（直查 PG post_statistics + Caffeine 缓存 + posts.real_like_count）。
     */
    public PostStatsVO getPostStats(long idOrPostId) {
        PostEntity post = requireAlivePost(idOrPostId);
        return postMetricsManager.getStats(post.getId(), post.getRealLikeCount() != null ? post.getRealLikeCount() : 0);
    }

    /**
     * C 端全量已发布帖子 ID 列表（上限 10000，用于内容池降级兜底）。
     */
    public List<PostIdItemVO> listAllPublishedIds(int limit) {
        if (limit <= 0) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "limit 必须为正整数");
        }
        int capped = Math.min(limit, PostConstants.LIST_ALL_MAX_LIMIT);
        List<PostIdRow> rows = postMapper.listAllPublishedIds(capped);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream()
                .map(r -> new PostIdItemVO(r.id(), r.createdAt() != null ? r.createdAt() : 0L))
                .toList();
    }

    /**
     * 批量查询公开已发布帖子详情（最多 50 条，保持输入顺序，自动过滤非已发布/已删帖）。
     */
    public List<PostDetailVO> batchGetPublicPostDetails(
            List<Long> postIds,
            long likeViewerUserId,
            long verifiedViewerUserId
    ) {
        if (postIds == null || postIds.isEmpty() || postIds.size() > PostConstants.BATCH_DETAIL_MAX_IDS) {
            throw new BusinessException(PostErrorCode.LIKE_BATCH_IDS_REQUIRED);
        }
        return batchBuildPublicDetails(postIds, likeViewerUserId, verifiedViewerUserId);
    }

    @Override
    public List<?> batchGetPublicPostDetails(List<Long> postIds, long viewerUserId) {
        if (postIds == null || postIds.isEmpty()) {
            return List.of();
        }
        List<Long> capped = postIds.size() > PostConstants.BATCH_DETAIL_MAX_IDS
                ? postIds.subList(0, PostConstants.BATCH_DETAIL_MAX_IDS)
                : postIds;
        return batchBuildPublicDetails(capped, viewerUserId, viewerUserId);
    }

    public List<PostDetailVO> batchBuildPublicDetails(
            List<Long> postIds,
            long likeViewerUserId,
            long verifiedViewerUserId
    ) {
        if (postIds == null || postIds.isEmpty()) {
            return List.of();
        }
        List<PostEntity> entities = postMapper.findByIds(postIds);
        if (entities == null || entities.isEmpty()) {
            return List.of();
        }
        Map<Long, PostEntity> entityById = new HashMap<>(entities.size());
        Set<Long> spaceIds = new HashSet<>();
        List<Long> publishedIds = new ArrayList<>();
        for (PostEntity e : entities) {
            if (e != null && !Boolean.TRUE.equals(e.getIsDeleted())
                    && e.getStatus() != null && e.getStatus() == PostStatus.PUBLISHED.getCode()) {
                entityById.put(e.getId(), e);
                publishedIds.add(e.getId());
                if (e.getSourceSpaceId() != null && e.getSourceSpaceId() > 0L) {
                    spaceIds.add(e.getSourceSpaceId());
                }
            }
        }
        if (publishedIds.isEmpty()) {
            return List.of();
        }

        Map<Long, List<TagVO>> tagsMap = tagService.batchGetTagsByPostIds(publishedIds);
        Map<Long, PostStatisticsEntity> statsMap = postMetricsManager.batchGetRawStats(publishedIds);
        Map<Long, String> spaceNames = spaceIds.isEmpty() ? Map.of() : accountManager.batchGetSpaceNames(spaceIds);
        Set<Long> likedPostIds = likeViewerUserId > 0L
                ? postLikeService.batchGetLikedPostIds(likeViewerUserId, publishedIds)
                : Set.of();

        List<PostDetailVO> ordered = new ArrayList<>(publishedIds.size());
        for (Long reqId : postIds) {
            PostEntity e = entityById.get(reqId);
            if (e == null) {
                continue;
            }
            PostDetailVO vo = buildBaseDetailVO(
                    e,
                    tagsMap.getOrDefault(e.getId(), List.of()),
                    statsMap.get(e.getId()),
                    spaceNames
            );
            vo.setLiked(likedPostIds.contains(e.getId()));
            PostDomainRules.applyPublicAuthorAndAnonymousProjection(vo, e, verifiedViewerUserId);
            ordered.add(vo);
        }
        return ordered;
    }

    public PostEntity requireAlivePost(long idOrPostId) {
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

    private PostDetailVO assembleDetailVO(PostEntity entity, boolean useCache) {
        long id = entity.getId();
        PostDetailVO vo = useCache ? postCacheManager.getPostDetail(id) : null;
        if (vo == null) {
            Map<Long, List<TagVO>> tagsMap = tagService.batchGetTagsByPostIds(List.of(id));
            PostStatisticsEntity stats = postMetricsManager.getRawStats(id);
            Map<Long, String> spaceNames = (entity.getSourceSpaceId() != null && entity.getSourceSpaceId() > 0L)
                    ? accountManager.batchGetSpaceNames(List.of(entity.getSourceSpaceId()))
                    : Map.of();
            vo = buildBaseDetailVO(entity, tagsMap.getOrDefault(id, List.of()), stats, spaceNames);
            if (useCache && entity.getStatus() != null && entity.getStatus() == PostStatus.PUBLISHED.getCode()) {
                postCacheManager.putPostDetail(id, vo);
            }
        } else {
            // 缓存命中时实时刷新统计计数、精选态与置顶过期态，防止返回已过期的置顶标记或陈旧点赞数
            long now = Instant.now().getEpochSecond();
            int realLike = entity.getRealLikeCount() != null ? entity.getRealLikeCount() : 0;
            vo.setStats(postMetricsManager.getStats(id, realLike));
            vo.setRealLikeCount(realLike);
            vo.setDisplayLikeCount(entity.getDisplayLikeCount() != null ? entity.getDisplayLikeCount() : 0);
            vo.setFeatured(Boolean.TRUE.equals(entity.getIsFeatured()));
            boolean effectivePinned = Boolean.TRUE.equals(entity.getIsPinned())
                    && (entity.getPinnedExpireAt() == null || entity.getPinnedExpireAt() > now);
            vo.setPinned(effectivePinned);
            vo.setPinnedAt(effectivePinned ? entity.getPinnedAt() : null);
            vo.setPinnedExpireAt(effectivePinned ? entity.getPinnedExpireAt() : null);
        }
        return vo;
    }

    private PostDetailVO buildBaseDetailVO(
            PostEntity e,
            List<TagVO> tags,
            PostStatisticsEntity stats,
            Map<Long, String> spaceNames
    ) {
        long now = Instant.now().getEpochSecond();
        PostDetailVO vo = postConverter.toBaseDetailVO(e);
        vo.setPostId(e.getPostId() != null ? e.getPostId() : e.getId());
        long ownerId = PostDomainRules.resolveOwnerUserId(e);
        vo.setSourceAuthorUserId(ownerId > 0L ? ownerId : null);
        vo.setTargetAudience(PostDomainRules.normalizeTargetAudience(e.getTargetAudience()));
        long spaceId = e.getSourceSpaceId() != null ? e.getSourceSpaceId() : 0L;
        vo.setSourceSpaceId(spaceId);
        String resolvedSpaceName = PostDomainRules.firstNonBlank(
                e.getSourceSpace(),
                spaceId > 0L ? spaceNames.get(spaceId) : ""
        );
        vo.setSourceSpace(resolvedSpaceName);
        vo.setSourceSpaceName(resolvedSpaceName);

        boolean effectivePinned = Boolean.TRUE.equals(e.getIsPinned())
                && (e.getPinnedExpireAt() == null || e.getPinnedExpireAt() > now);
        vo.setPinned(effectivePinned);
        vo.setPinnedAt(effectivePinned ? e.getPinnedAt() : null);
        vo.setPinnedExpireAt(effectivePinned ? e.getPinnedExpireAt() : null);
        vo.setTags(tags != null ? tags : List.of());
        vo.setMedia(e.getMedia() != null ? e.getMedia() : List.of());
        vo.setTemplateGroupId(e.getTemplateGroupId() != null ? e.getTemplateGroupId() : 0L);
        vo.setTemplateItemId(e.getTemplateItemId() != null ? e.getTemplateItemId() : 0L);
        vo.setStats(PostMetricsManager.toVO(e.getId(), stats, vo.getRealLikeCount()));
        return vo;
    }

    private PostSummaryVO toSummaryVO(
            PostEntity e,
            List<TagVO> tags,
            PostPublishTaskEntity task,
            PostScenePinEntity scenePin,
            long nowSec
    ) {
        PostSummaryVO vo = postConverter.toBaseSummaryVO(e);
        vo.setPostId(e.getPostId() != null ? e.getPostId() : e.getId());
        vo.setCoverImageUrl(PostDomainRules.firstNonBlank(e.getCoverImageUrl(), e.getCoverUrl()));
        vo.setTargetAudience(PostDomainRules.normalizeTargetAudience(e.getTargetAudience()));
        if (scenePin != null) {
            vo.setPinned(true);
            vo.setPinnedAt(scenePin.getPinnedAt());
            vo.setPinnedExpireAt(scenePin.getExpireAt());
            vo.setPinType(PostDomainRules.pinTypeToString(scenePin.getPinType()));
        } else {
            boolean pinned = Boolean.TRUE.equals(e.getIsPinned())
                    && (e.getPinnedExpireAt() == null || e.getPinnedExpireAt() > nowSec);
            vo.setPinned(pinned);
            vo.setPinnedAt(pinned ? e.getPinnedAt() : null);
            vo.setPinnedExpireAt(pinned ? e.getPinnedExpireAt() : null);
        }
        vo.setTemplateGroupId(e.getTemplateGroupId() != null ? e.getTemplateGroupId() : 0L);
        vo.setTemplateItemId(e.getTemplateItemId() != null ? e.getTemplateItemId() : 0L);
        vo.setTags(tags != null ? tags : List.of());
        int status = vo.getStatus();
        vo.setTotalPoints(status == PostStatus.PUBLISHED.getCode()
                ? (Boolean.TRUE.equals(e.getIsFeatured()) ? 30 : 10)
                : 0);
        if (task != null) {
            vo.setScheduledAt(task.getScheduledAt());
            vo.setScheduleFailureCode(task.getFailureCode());
            vo.setScheduleFailureReason(task.getFailureReason());
            vo.setScheduleAttempt(task.getAttemptCount());
        }
        return vo;
    }

    private static void attachScheduleInfo(PostDetailVO vo, PostPublishTaskEntity task) {
        if (task == null) {
            return;
        }
        vo.setScheduledAt(task.getScheduledAt());
        vo.setScheduleFailureCode(task.getFailureCode());
        vo.setScheduleFailureReason(task.getFailureReason());
        vo.setScheduleAttempt(task.getAttemptCount());
    }

    private static Long parseTimeOrNull(String raw, boolean endOfDay) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        OffsetDateTime parsed = endOfDay ? FlexibleTimeParser.parseEndTime(raw) : FlexibleTimeParser.parseFlexible(raw);
        if (parsed == null) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "不支持的时间格式: " + raw);
        }
        return parsed.toEpochSecond();
    }
}
