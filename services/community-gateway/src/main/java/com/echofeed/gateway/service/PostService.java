package com.echofeed.gateway.service;

import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.common.SuccessResponse;
import com.echofeed.api.post.dto.post.CreatePostResponse;
import com.echofeed.api.post.dto.post.PostDetailDTO;
import com.echofeed.api.post.dto.template.TemplateGroupListResponse;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.converter.GatewayPostDtoConverter;
import com.echofeed.gateway.dto.CreatePostReqDTO;
import com.echofeed.gateway.dto.TemplateGroupQueryDTO;
import com.echofeed.gateway.dto.UpdatePostReqDTO;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.interceptor.GatewayChannelContext;
import com.echofeed.gateway.manager.FeedCardAssembler;
import com.echofeed.gateway.manager.FeedRecallManager;
import com.echofeed.gateway.manager.PostDownstreamManager;
import com.echofeed.gateway.model.PostProjection;
import com.echofeed.gateway.vo.BatchPostsVO;
import com.echofeed.gateway.vo.FeedCardVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 帖子批量详情聚合、状态校验及 C 端读写强类型代理服务（下沉原 {@code PostController} 参数解析与业务编排）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PostService {

    private final PostDownstreamManager postManager;
    private final FeedRecallManager recallManager;
    private final FeedCardAssembler cardAssembler;
    private final GatewayPostDtoConverter dtoConverter;

    /**
     * 批量查询 discover / featured 帖子详情（兼容多值 postIds、逗号分隔及旧参数 post_ids），保留下架占位语义。
     */
    public BatchPostsVO batchGetPosts(
            List<String> postIdParams,
            String legacyPostIds,
            String scene,
            UserContext viewer
    ) {
        if (viewer == null) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
        List<Long> ids = parseAndValidateBatchPostIds(postIdParams, legacyPostIds);
        Long userId = (viewer.isAuthenticated() && viewer.getUserId() != null && viewer.getUserId() > 0L)
                ? viewer.getUserId() : null;

        if (CommunityConstants.SCENE_FEATURED.equals(scene)) {
            Long offlineId = findOfflinePostIdGracefully(ids, CommunityConstants.COMMUNITY_TYPE_FEATURED, userId);
            if (offlineId != null) {
                return BatchPostsVO.ofOffline(fillOfflinePosts(List.of(offlineId), List.of()),
                        CommunityConstants.FEED_CARD_STATUS_OFFLINE);
            }
            List<FeedCardVO> cards;
            try {
                cards = new ArrayList<>(fetchFeaturedPostCards(ids, userId));
            } catch (BusinessException ex) {
                if (isPostRemoved(ex)) {
                    return BatchPostsVO.ofOffline(fillOfflinePosts(ids, List.of()),
                            CommunityConstants.FEED_CARD_STATUS_OFFLINE);
                }
                throw ex;
            }
            FeedCardAssembler.prependCoverImages(cards, CommunityConstants.COVER_TYPE_TEXT, CommunityConstants.COVER_TYPE_VIDEO);
            FeedCardAssembler.applyChannelCommentsCapability(cards, GatewayChannelContext.isCommentsEnabled());
            if (cards.size() < ids.size()) {
                return BatchPostsVO.ofOffline(fillOfflinePosts(ids, cards), CommunityConstants.FEED_CARD_STATUS_OFFLINE);
            }
            return BatchPostsVO.ofPosts(cards);
        }

        Long offlineId = findOfflinePostIdGracefully(ids, CommunityConstants.COMMUNITY_TYPE_DISCOVER, userId);
        if (offlineId != null) {
            return BatchPostsVO.ofOffline(fillOfflinePosts(List.of(offlineId), List.of()),
                    CommunityConstants.FEED_CARD_STATUS_OFFLINE);
        }
        List<FeedCardVO> cards;
        try {
            cards = new ArrayList<>(fetchDiscoverPostCards(ids, userId));
        } catch (BusinessException ex) {
            if (isPostRemoved(ex)) {
                return BatchPostsVO.ofOffline(fillOfflinePosts(ids, List.of()),
                        CommunityConstants.FEED_CARD_STATUS_OFFLINE);
            }
            throw ex;
        }
        if (cards.size() < ids.size()) {
            return BatchPostsVO.ofOffline(fillOfflinePosts(ids, cards), CommunityConstants.FEED_CARD_STATUS_OFFLINE);
        }
        FeedCardAssembler.prependCoverImages(cards, CommunityConstants.COVER_TYPE_TEXT);
        for (FeedCardVO card : cards) {
            cardAssembler.formatDiscoverCard(card);
        }
        return BatchPostsVO.ofPosts(cards);
    }

    /**
     * 查询单帖完整详情。
     */
    public PostApiResponse<PostDetailDTO> getPostDetail(String rawId, UserContext viewer) {
        if (viewer == null) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
        long postId = requirePositivePostId(rawId);
        Long userId = (viewer.isAuthenticated() && viewer.getUserId() != null && viewer.getUserId() > 0L)
                ? viewer.getUserId() : null;
        return postManager.getPostDetail(postId, userId);
    }

    /**
     * C 端创建自有帖子（透传可选 X-Idempotency-Key）。
     */
    public PostApiResponse<CreatePostResponse> createOwnPost(
            CreatePostReqDTO dto,
            String idempotencyKey,
            UserContext user
    ) {
        requireAuthenticatedUser(user);
        return postManager.createOwnPost(idempotencyKey, dtoConverter.toCreateOwnPostRequest(dto));
    }

    /**
     * C 端编辑自有帖子（以路径参数 postId 为权威目标 ID）。
     */
    public PostApiResponse<SuccessResponse> updateOwnPost(
            String rawId,
            UpdatePostReqDTO dto,
            UserContext user
    ) {
        requireAuthenticatedUser(user);
        long postId = requirePositivePostId(rawId);
        return postManager.updateOwnPost(dtoConverter.toUpdateOwnPostRequest(dto, postId));
    }

    /**
     * C 端删除自有帖子。
     */
    public PostApiResponse<SuccessResponse> deleteOwnPost(String rawId, UserContext user) {
        requireAuthenticatedUser(user);
        long postId = requirePositivePostId(rawId);
        return postManager.deleteOwnPost(postId);
    }

    /**
     * 查询可用发帖封面模板组列表（支持 GET Query 参数与 POST JSON 体双入口，缺省目标受众 discover=1）。
     */
    public PostApiResponse<TemplateGroupListResponse> getAvailableTemplateGroups(
            String rawTargetAudience,
            TemplateGroupQueryDTO body,
            UserContext viewer
    ) {
        if (viewer == null) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
        int audience = CommunityConstants.TARGET_AUDIENCE_DISCOVER;
        if (rawTargetAudience != null && !rawTargetAudience.isBlank()) {
            Long parsed = parsePositiveId(rawTargetAudience);
            if (parsed == null) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：target_audience 必须为正整数", "invalid_params");
            }
            audience = parsed.intValue();
        } else if (body != null && body.getTargetAudience() != null && body.getTargetAudience() > 0) {
            audience = body.getTargetAudience();
        }
        return postManager.getAvailableTemplateGroups(audience);
    }

    /**
     * 查询单帖在架状态（1=在线，0=离线），供精选频道点赞前置校验复用。
     */
    public int getPostStatus(long postId, int communityType, Long userId) {
        List<PostProjection> projections = recallManager.batchReadPostsWithFallback(
                List.of(postId), communityType, userId);
        if (projections == null || projections.isEmpty()) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "empty forward projection for post_id=" + postId, "upstream_unavailable");
        }
        for (PostProjection projection : projections) {
            if (projection != null && (projection.getId() == postId || projection.getPostId() == postId)) {
                return projection.isOnline() ? 1 : 0;
            }
        }
        PostProjection first = projections.get(0);
        return (first != null && first.isOnline()) ? 1 : 0;
    }

    /**
     * 单次批量校验帖子在架状态：按请求顺序返回首个明确离线的帖子 ID；全部在线或未命中时返回 null。
     */
    public Long findFirstOfflinePostId(List<Long> postIds, int communityType, Long userId) {
        if (postIds == null || postIds.isEmpty()) {
            return null;
        }
        List<PostProjection> projections = recallManager.batchReadPostsWithFallback(postIds, communityType, userId);
        if (projections == null || projections.isEmpty()) {
            return null;
        }
        Map<Long, PostProjection> byId = new HashMap<>(projections.size());
        for (PostProjection projection : projections) {
            if (projection == null) {
                continue;
            }
            if (projection.getId() > 0L) {
                byId.put(projection.getId(), projection);
            }
            if (projection.getPostId() > 0L) {
                byId.putIfAbsent(projection.getPostId(), projection);
            }
        }
        for (Long id : postIds) {
            PostProjection projection = byId.get(id);
            if (projection != null && !projection.isOnline()) {
                return id;
            }
        }
        return null;
    }

    private List<FeedCardVO> fetchDiscoverPostCards(List<Long> postIds, Long userId) {
        if (postIds == null || postIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<PostProjection> projections = postManager.batchGetPostDetails(
                postIds, CommunityConstants.COMMUNITY_TYPE_DISCOVER, userId);
        List<FeedCardVO> cards = new ArrayList<>(projections.size());
        Set<Long> seen = new HashSet<>(projections.size());
        Instant now = Instant.now();

        for (PostProjection p : projections) {
            if (!seen.add(p.getId())) {
                throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                        "community: current post identity unavailable", "upstream_unavailable");
            }
            if (!p.isOnline()) {
                log.info("batchGetPosts 过滤下架帖 post_id={}", p.getId());
                continue;
            }
            if (!cardAssembler.targetedAt(p, CommunityConstants.TARGET_AUDIENCE_DISCOVER)) {
                log.info("batchGetPosts 过滤非 discover 目标受众帖 post_id={}", p.getId());
                continue;
            }
            if (!cardAssembler.isValidCurrentDiscoverPost(p)) {
                throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                        "community: current post identity unavailable", "upstream_unavailable");
            }
            cards.add(cardAssembler.toFeedCard(p, CommunityConstants.SCENE_DISCOVER, now));
        }
        return cards;
    }

    private List<FeedCardVO> fetchFeaturedPostCards(List<Long> postIds, Long userId) {
        if (postIds == null || postIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<PostProjection> projections = postManager.batchGetPostDetails(
                postIds, CommunityConstants.COMMUNITY_TYPE_FEATURED, userId);
        List<FeedCardVO> cards = new ArrayList<>(projections.size());
        Instant now = Instant.now();

        for (PostProjection p : projections) {
            if (!p.isOnline()) {
                log.info("batchGetFeaturedPosts 过滤下架帖 post_id={}", p.getId());
                continue;
            }
            if (!cardAssembler.targetedAt(p, CommunityConstants.TARGET_AUDIENCE_FEATURED)) {
                log.info("batchGetFeaturedPosts 过滤非 featured 目标受众帖 post_id={}", p.getId());
                continue;
            }
            FeedCardVO card = cardAssembler.toFeedCard(p, CommunityConstants.SCENE_FEATURED, now);
            card.setDisplayLikeCount(p.getRealLikeCount());
            cards.add(card);
        }
        return cards;
    }

    private Long findOfflinePostIdGracefully(List<Long> ids, int communityType, Long userId) {
        try {
            return findFirstOfflinePostId(ids, communityType, userId);
        } catch (Exception ex) {
            log.debug("批量查帖前状态检查异常（放行继续走 batch-detail）count={} err={}", ids.size(), ex.getMessage());
            return null;
        }
    }

    private static List<FeedCardVO> fillOfflinePosts(List<Long> ids, List<FeedCardVO> cards) {
        Map<Long, FeedCardVO> byId = new HashMap<>();
        if (cards != null) {
            for (FeedCardVO card : cards) {
                byId.put(card.getId(), card);
                if (card.getPostId() != null && card.getPostId() > 0L) {
                    byId.put(card.getPostId(), card);
                }
            }
        }
        List<FeedCardVO> out = new ArrayList<>(ids.size());
        for (Long id : ids) {
            FeedCardVO found = byId.get(id);
            if (found != null) {
                out.add(found);
            } else {
                FeedCardVO offline = new FeedCardVO();
                offline.setId(id);
                offline.setPostId(id);
                offline.setStatus(CommunityConstants.FEED_CARD_STATUS_OFFLINE);
                out.add(offline);
            }
        }
        return out;
    }

    private static List<Long> parseAndValidateBatchPostIds(List<String> postIdParams, String legacyPostIds) {
        List<Long> parsed = new ArrayList<>();
        if (postIdParams != null && !postIdParams.isEmpty()) {
            for (String token : postIdParams) {
                parsed.addAll(parseIdList(token));
            }
        } else if (legacyPostIds != null && !legacyPostIds.isBlank()) {
            parsed.addAll(parseIdList(legacyPostIds));
        }
        if (parsed.isEmpty()) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：postIds 必填", "invalid_params");
        }
        if (parsed.size() > CommunityConstants.MAX_BATCH_POST_IDS) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：postIds 单次最多 50 个", "invalid_params");
        }
        return new ArrayList<>(new LinkedHashSet<>(parsed));
    }

    private static List<Long> parseIdList(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String[] parts = raw.split(",");
        List<Long> out = new ArrayList<>(parts.length);
        for (String part : parts) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            Long id = parsePositiveId(p);
            if (id == null) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：postIds 必须为正整数", "invalid_params");
            }
            out.add(id);
        }
        return out;
    }

    private static long requirePositivePostId(String raw) {
        Long id = parsePositiveId(raw);
        if (id == null) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：帖子 ID 必须为正整数", "invalid_params");
        }
        return id;
    }

    private static Long parsePositiveId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(raw.trim());
            return id > 0L ? id : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static void requireAuthenticatedUser(UserContext user) {
        if (user == null || !user.isAuthenticated() || user.getUserId() == null || user.getUserId() <= 0L) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
    }

    private static boolean isPostRemoved(BusinessException ex) {
        return ex.getErrorCode() == GatewayErrorCode.POST_OFFLINE
                || ex.getErrorCode() == GatewayErrorCode.POST_NOT_FOUND
                || ex.getCode() == CommunityConstants.CODE_GONE
                || ex.getCode() == CommunityConstants.CODE_NOT_FOUND;
    }
}
