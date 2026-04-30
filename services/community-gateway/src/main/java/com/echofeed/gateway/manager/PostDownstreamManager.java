package com.echofeed.gateway.manager;

import com.echofeed.api.post.client.CommunityPinFeignClient;
import com.echofeed.api.post.client.CommunityPostFeignClient;
import com.echofeed.api.post.client.CommunityPostProxyFeignClient;
import com.echofeed.api.post.client.ContributionRankFeignClient;
import com.echofeed.api.post.dto.clue.ClueSubmitResponse;
import com.echofeed.api.post.dto.clue.SubmitClueRequest;
import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.common.SuccessResponse;
import com.echofeed.api.post.dto.post.ActivePinsResponse;
import com.echofeed.api.post.dto.post.ActiveScenePinDTO;
import com.echofeed.api.post.dto.post.BatchPostDetailRequest;
import com.echofeed.api.post.dto.post.CreateOwnPostRequest;
import com.echofeed.api.post.dto.post.CreatePostResponse;
import com.echofeed.api.post.dto.post.LikePostRequest;
import com.echofeed.api.post.dto.post.LikeResultDTO;
import com.echofeed.api.post.dto.post.ListAllPostsRequest;
import com.echofeed.api.post.dto.post.MediaItemDTO;
import com.echofeed.api.post.dto.post.PostActionRequest;
import com.echofeed.api.post.dto.post.PostDetailBatchResponse;
import com.echofeed.api.post.dto.post.PostDetailDTO;
import com.echofeed.api.post.dto.post.PostIdItemDTO;
import com.echofeed.api.post.dto.post.PostIdListResponse;
import com.echofeed.api.post.dto.post.UpdateOwnPostRequest;
import com.echofeed.api.post.dto.rank.FeaturedPostsResponseDTO;
import com.echofeed.api.post.dto.rank.ScoreRulesResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceDetailResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceRankResponseDTO;
import com.echofeed.api.post.dto.tag.TagTreeNodeDTO;
import com.echofeed.api.post.dto.tag.TagTreeRequest;
import com.echofeed.api.post.dto.tag.TagTreeResponse;
import com.echofeed.api.post.dto.template.AvailableTemplateGroupsRequest;
import com.echofeed.api.post.dto.template.TemplateGroupListResponse;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.converter.FeedCardConverter;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.exception.ClueBusinessException;
import com.echofeed.gateway.exception.CommentGatewayException;
import com.echofeed.gateway.exception.DownstreamPassthroughException;
import com.echofeed.gateway.model.ActiveScenePin;
import com.echofeed.gateway.model.PostProjection;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * 帖子、置顶、线索、标签、C 端发帖代理与月度贡献榜下游管理器：
 * 统一封装 4 个 {@code community-post} 声明式 OpenFeign 客户端调用及精确错误码转换。
 */
@Slf4j
@Component
public class PostDownstreamManager {

    private static final int MEDIA_TYPE_VIDEO = 2;
    private static final int CODE_POST_NOT_FOUND_LEGACY = 20030001;
    private static final int CODE_POST_OFFLINE_LEGACY = 20030002;

    private final CommunityPostFeignClient postFeignClient;
    private final CommunityPinFeignClient pinFeignClient;
    private final CommunityPostProxyFeignClient postProxyFeignClient;
    private final ContributionRankFeignClient contributionRankFeignClient;
    private final FeedCardConverter feedCardConverter;

    @Autowired
    public PostDownstreamManager(
            @Lazy ObjectProvider<CommunityPostFeignClient> postFeignClientProvider,
            @Lazy ObjectProvider<CommunityPinFeignClient> pinFeignClientProvider,
            @Lazy ObjectProvider<CommunityPostProxyFeignClient> postProxyFeignClientProvider,
            @Lazy ObjectProvider<ContributionRankFeignClient> contributionRankFeignClientProvider,
            FeedCardConverter feedCardConverter
    ) {
        this(
                postFeignClientProvider != null ? postFeignClientProvider.getIfAvailable() : null,
                pinFeignClientProvider != null ? pinFeignClientProvider.getIfAvailable() : null,
                postProxyFeignClientProvider != null ? postProxyFeignClientProvider.getIfAvailable() : null,
                contributionRankFeignClientProvider != null ? contributionRankFeignClientProvider.getIfAvailable() : null,
                feedCardConverter
        );
    }

    public PostDownstreamManager(
            CommunityPostFeignClient postFeignClient,
            CommunityPinFeignClient pinFeignClient,
            CommunityPostProxyFeignClient postProxyFeignClient,
            ContributionRankFeignClient contributionRankFeignClient,
            FeedCardConverter feedCardConverter
    ) {
        this.postFeignClient = postFeignClient;
        this.pinFeignClient = pinFeignClient;
        this.postProxyFeignClient = postProxyFeignClient;
        this.contributionRankFeignClient = contributionRankFeignClient;
        this.feedCardConverter = feedCardConverter;
    }

    public boolean isPostClientAvailable() {
        return postFeignClient != null;
    }

    public boolean isPinClientAvailable() {
        return pinFeignClient != null;
    }

    /**
     * 批量查询帖子公开详情并转换为网关内部 {@link PostProjection}。
     */
    public List<PostProjection> batchGetPostDetails(List<Long> postIds, int communityType, Long userId) {
        if (postIds == null || postIds.isEmpty()) {
            return Collections.emptyList();
        }
        requirePostClient();
        BatchPostDetailRequest request = BatchPostDetailRequest.builder()
                .postIds(postIds)
                .communityType(communityType > 0 ? communityType : null)
                .userId(userId != null && userId > 0L ? userId : null)
                .build();
        try {
            PostApiResponse<PostDetailBatchResponse> resp = postFeignClient.batchGetPostDetails(request);
            PostDetailBatchResponse data = unwrapPostResponse(resp, "batchGetPostDetails");
            if (data == null || data.getList() == null) {
                return Collections.emptyList();
            }
            List<PostProjection> out = new ArrayList<>(data.getList().size());
            for (PostDetailDTO dto : data.getList()) {
                if (dto != null) {
                    out.add(toProjection(dto));
                }
            }
            return out;
        } catch (FeignDownstreamException ex) {
            throw mapPostFeignException(ex, "batchGetPostDetails");
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("community-post batch-detail 请求异常 err={}", ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "post batch-detail failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    /**
     * 拉取全量已发布帖子 ID 列表（供内容池故障时降级兜底）。
     */
    public List<Long> getAllPostIds(int limit) {
        requirePostClient();
        try {
            PostApiResponse<PostIdListResponse> resp = postFeignClient.getAllPostIds(
                    ListAllPostsRequest.builder().limit(limit).build());
            PostIdListResponse data = unwrapPostResponse(resp, "getAllPostIds");
            if (data == null || data.getList() == null) {
                return Collections.emptyList();
            }
            List<Long> ids = new ArrayList<>(data.getList().size());
            for (PostIdItemDTO item : data.getList()) {
                if (item != null && item.getId() != null && item.getId() > 0L) {
                    ids.add(item.getId());
                }
            }
            return ids;
        } catch (FeignDownstreamException ex) {
            throw mapPostFeignException(ex, "getAllPostIds");
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("community-post posts/all 请求异常 err={}", ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "post list-all failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    /**
     * 查询指定业务场景下生效中的置顶帖子列表（走 50ms 极速超时档位 {@link CommunityPinFeignClient}）。
     */
    public List<ActiveScenePin> getActiveScenePins(String scene) {
        if (pinFeignClient == null) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "community-pin client unavailable", "upstream_unavailable");
        }
        String effectiveScene = (scene != null && !scene.isBlank()) ? scene.trim() : CommunityConstants.SCENE_DISCOVER;
        try {
            ApiResponse<ActivePinsResponse> resp = pinFeignClient.listActivePins(effectiveScene);
            if (resp == null || !resp.isSuccess()) {
                int code = resp != null ? resp.getCode() : -1;
                throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                        "active pins code=" + code, "upstream_unavailable");
            }
            ActivePinsResponse data = resp.getData();
            if (data == null || data.getList() == null) {
                return Collections.emptyList();
            }
            List<ActiveScenePin> out = new ArrayList<>(data.getList().size());
            for (ActiveScenePinDTO dto : data.getList()) {
                if (dto != null) {
                    out.add(feedCardConverter.toActiveScenePin(dto));
                }
            }
            return out;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "active pins failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    /**
     * 执行点赞或取消点赞操作（帖子下架/不存在映射为 {@code postOffline=true} 回执）。
     */
    public ToggleLikeOutcome toggleLike(long uid, long postId, String action) {
        requirePostClient();
        boolean isLike = CommunityConstants.LIKE_ACTION_LIKE.equals(action);
        if (!isLike && !CommunityConstants.LIKE_ACTION_UNLIKE.equals(action)) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "unsupported toggle-like action: " + action, "invalid_params");
        }
        try {
            PostApiResponse<LikeResultDTO> resp = isLike
                    ? postFeignClient.likePost(LikePostRequest.builder().id(postId).userId(uid).build())
                    : postFeignClient.unlikePost(PostActionRequest.builder().id(postId).userId(uid).build());
            LikeResultDTO data = unwrapPostResponse(resp, isLike ? "likePost" : "unlikePost");
            if (data == null) {
                return new ToggleLikeOutcome(false, isLike, false, 0, false, 0);
            }
            int status = data.getStatus() != null ? data.getStatus() : 0;
            if (isLike) {
                return new ToggleLikeOutcome(
                        data.isSuccess(),
                        true,
                        !data.isAlreadyLiked(),
                        data.getDisplayLikeCount(),
                        false,
                        status
                );
            }
            return new ToggleLikeOutcome(
                    data.isSuccess(),
                    false,
                    !data.isNotLiked(),
                    data.getDisplayLikeCount(),
                    false,
                    status
            );
        } catch (FeignDownstreamException ex) {
            BusinessException mapped = mapPostFeignException(ex, "toggleLike");
            if (isPostNotFoundOrOffline(mapped)) {
                return new ToggleLikeOutcome(false, false, false, 0, true, CommunityConstants.FEED_CARD_STATUS_OFFLINE);
            }
            throw mapped;
        } catch (BusinessException ex) {
            if (isPostNotFoundOrOffline(ex)) {
                return new ToggleLikeOutcome(false, false, false, 0, true, CommunityConstants.FEED_CARD_STATUS_OFFLINE);
            }
            throw ex;
        } catch (Exception ex) {
            log.warn("community-post 点赞请求异常 post_id={} action={} err={}", postId, action, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "toggle like failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    /**
     * 提交社区投稿线索（严格执行错误码白名单映射与匿名态回执一致性校验）。
     */
    public ClueSubmitResponse submitClue(SubmitClueRequest request) {
        if (postFeignClient == null) {
            throw new ClueBusinessException(500, "result_unknown");
        }
        try {
            PostApiResponse<ClueSubmitResponse> resp = postFeignClient.submitClue(request);
            if (resp == null) {
                throw new ClueBusinessException(500, "result_unknown");
            }
            if (resp.getCode() != 0) {
                ClueBusinessException.PublicClueError pub =
                        new ClueBusinessException(resp.getCode(), resp.getReason()).toPublicError();
                throw new ClueBusinessException(pub.code(), pub.reason());
            }
            if (resp.getReason() != null && !resp.getReason().isBlank()) {
                throw new ClueBusinessException(500, "result_unknown");
            }
            ClueSubmitResponse data = resp.getData();
            boolean requestedAnonymous = Boolean.TRUE.equals(request.getAnonymousEnabled());
            if (data == null
                    || !data.isSuccess()
                    || (requestedAnonymous && data.getAnonymousEnabled() == null)
                    || (data.getAnonymousEnabled() != null && data.getAnonymousEnabled() != requestedAnonymous)) {
                throw new ClueBusinessException(500, "result_unknown");
            }
            return data;
        } catch (ClueBusinessException ex) {
            throw ex;
        } catch (FeignDownstreamException ex) {
            if (ex.isServerError() || ex.getCode() == 0) {
                throw new ClueBusinessException(500, "result_unknown");
            }
            ClueBusinessException.PublicClueError pub =
                    new ClueBusinessException(ex.getCode(), ex.getReason()).toPublicError();
            throw new ClueBusinessException(pub.code(), pub.reason());
        } catch (Exception ex) {
            log.warn("community-post 线索提交异常 err={}", ex.getMessage());
            throw new ClueBusinessException(500, "result_unknown");
        }
    }

    /**
     * 查询指定目标投放频道的标签分类树。
     */
    public List<TagTreeNodeDTO> getTagsTree(int targetAudience) {
        requirePostClient();
        try {
            PostApiResponse<TagTreeResponse> resp = postFeignClient.getTagsTree(
                    TagTreeRequest.builder().targetAudience(targetAudience).build());
            TagTreeResponse data = unwrapPostResponse(resp, "getTagsTree");
            return (data != null && data.getList() != null) ? data.getList() : Collections.emptyList();
        } catch (FeignDownstreamException ex) {
            throw mapPostFeignException(ex, "getTagsTree");
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("community-post tags-tree 请求异常 err={}", ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "tags tree failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    // ==================== C 端帖子强类型代理（保留下游 4xx 业务语义） ====================

    public PostApiResponse<PostDetailDTO> getPostDetail(long postId, Long userId) {
        return invokePostProxy("getPostDetail",
                () -> postProxyFeignClient.getPostDetail(postId, userId != null && userId > 0L ? userId : null));
    }

    public PostApiResponse<CreatePostResponse> createOwnPost(String idempotencyKey, CreateOwnPostRequest request) {
        String cleanKey = (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey.trim() : null;
        return invokePostProxy("createOwnPost", () -> postProxyFeignClient.createOwnPost(cleanKey, request));
    }

    public PostApiResponse<SuccessResponse> updateOwnPost(UpdateOwnPostRequest request) {
        return invokePostProxy("updateOwnPost", () -> postProxyFeignClient.updateOwnPost(request));
    }

    public PostApiResponse<SuccessResponse> deleteOwnPost(long postId) {
        return invokePostProxy("deleteOwnPost",
                () -> postProxyFeignClient.deleteOwnPost(PostActionRequest.builder().id(postId).build()));
    }

    public PostApiResponse<TemplateGroupListResponse> getAvailableTemplateGroups(int targetAudience) {
        return invokePostProxy("getAvailableTemplateGroups",
                () -> postProxyFeignClient.getAvailableTemplateGroups(
                        AvailableTemplateGroupsRequest.builder().targetAudience(targetAudience).build()));
    }

    // ==================== 月度贡献榜强类型代理（精确保留 403 space_detail_forbidden） ====================

    public PostApiResponse<SpaceRankResponseDTO> getContributionRank(String month) {
        return invokeRankProxy("getContributionRank", () -> contributionRankFeignClient.getContributionRank(month));
    }

    public PostApiResponse<SpaceDetailResponseDTO> getSpaceDetail(String month, Long spaceId, String cursor, Integer size) {
        return invokeRankProxy("getSpaceDetail",
                () -> contributionRankFeignClient.getSpaceDetail(month, spaceId, cursor, size));
    }

    public PostApiResponse<FeaturedPostsResponseDTO> getFeaturedPosts(String month, Long spaceId, String cursor, Integer size) {
        return invokeRankProxy("getFeaturedPosts",
                () -> contributionRankFeignClient.getFeaturedPosts(month, spaceId, cursor, size));
    }

    public PostApiResponse<ScoreRulesResponseDTO> getRankRules() {
        return invokeRankProxy("getRankRules", contributionRankFeignClient::getRules);
    }

    private <T> PostApiResponse<T> invokePostProxy(String opName, Supplier<PostApiResponse<T>> call) {
        if (postProxyFeignClient == null) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "community-post proxy client unavailable", "upstream_unavailable");
        }
        try {
            PostApiResponse<T> resp = call.get();
            if (resp == null) {
                throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                        "post proxy " + opName + " returned empty response", "upstream_unavailable");
            }
            return resp;
        } catch (FeignDownstreamException ex) {
            if (ex.isClientError()) {
                int code = ex.getCode() != 0 ? ex.getCode() : ex.getDownstreamStatus();
                throw new DownstreamPassthroughException(ex.getDownstreamStatus(), code, ex.getMessage(), ex.getReason());
            }
            log.warn("community-post 代理 HTTP 5xx op={} status={}", opName, ex.getDownstreamStatus());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "post proxy http=" + ex.getDownstreamStatus(), "upstream_unavailable", ex);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("community-post 代理请求异常 op={} err={}", opName, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "post proxy failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    private <T> PostApiResponse<T> invokeRankProxy(String opName, Supplier<PostApiResponse<T>> call) {
        if (contributionRankFeignClient == null) {
            throw CommentGatewayException.upstreamUnavailable();
        }
        try {
            PostApiResponse<T> resp = call.get();
            if (resp == null) {
                throw CommentGatewayException.upstreamUnavailable();
            }
            return resp;
        } catch (FeignDownstreamException ex) {
            if (ex.isClientError()) {
                int code = ex.getCode() != 0 ? ex.getCode() : ex.getDownstreamStatus();
                throw new DownstreamPassthroughException(ex.getDownstreamStatus(), code, ex.getMessage(), ex.getReason());
            }
            log.warn("contribution-rank 上游 HTTP 5xx op={} status={}", opName, ex.getDownstreamStatus());
            throw CommentGatewayException.upstreamUnavailable();
        } catch (DownstreamPassthroughException | CommentGatewayException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("contribution-rank 上游请求异常 op={} err={}", opName, ex.getMessage());
            throw CommentGatewayException.upstreamUnavailable();
        }
    }

    private PostProjection toProjection(PostDetailDTO dto) {
        PostProjection p = feedCardConverter.fromPostDetailDTO(dto);
        List<String> imageUrls = new ArrayList<>();
        String videoUrl = "";
        int videoDuration = 0;
        if (dto.getMedia() != null) {
            for (MediaItemDTO m : dto.getMedia()) {
                if (m == null || m.getUrl() == null || m.getUrl().isEmpty()) {
                    continue;
                }
                int mediaType = m.getType() != null ? m.getType() : 0;
                if (mediaType == MEDIA_TYPE_VIDEO && videoUrl.isEmpty()) {
                    videoUrl = m.getUrl();
                    videoDuration = m.getDuration() != null ? m.getDuration() : 0;
                } else if (mediaType != MEDIA_TYPE_VIDEO) {
                    imageUrls.add(m.getUrl());
                }
            }
        }
        if (dto.getVideoUrl() != null && !dto.getVideoUrl().isEmpty()) {
            videoUrl = dto.getVideoUrl();
        }
        if (dto.getVideoDuration() > 0) {
            videoDuration = dto.getVideoDuration();
        }
        if (dto.getPostType() == CommunityConstants.POST_TYPE_VIDEO
                && dto.getCoverUrl() != null && !dto.getCoverUrl().isEmpty()) {
            p.setCoverImageUrl(dto.getCoverUrl());
        }
        p.setImages(imageUrls);
        p.setVideoUrl(videoUrl);
        p.setVideoDuration(videoDuration);
        return p;
    }

    private void requirePostClient() {
        if (postFeignClient == null) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "community-post client unavailable", "upstream_unavailable");
        }
    }

    private static <T> T unwrapPostResponse(PostApiResponse<T> resp, String opName) {
        if (resp == null) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "post " + opName + " returned empty response", "upstream_unavailable");
        }
        int code = resp.getCode();
        if (code != 0) {
            String msg = resp.getMessage() != null ? resp.getMessage() : "";
            if (code == CommunityConstants.CODE_NOT_FOUND || code == CODE_POST_NOT_FOUND_LEGACY) {
                throw new BusinessException(GatewayErrorCode.POST_NOT_FOUND, msg, "");
            }
            if (code == CommunityConstants.CODE_GONE || code == CODE_POST_OFFLINE_LEGACY) {
                throw new BusinessException(GatewayErrorCode.POST_OFFLINE, msg, "");
            }
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "code=" + code + " message=" + msg, "upstream_unavailable");
        }
        return resp.getData();
    }

    private static BusinessException mapPostFeignException(FeignDownstreamException ex, String opName) {
        int code = ex.getCode();
        int status = ex.getDownstreamStatus();
        if (code == CommunityConstants.CODE_NOT_FOUND || code == CODE_POST_NOT_FOUND_LEGACY
                || status == CommunityConstants.CODE_NOT_FOUND) {
            return new BusinessException(GatewayErrorCode.POST_NOT_FOUND, ex.getMessage(), "", ex);
        }
        if (code == CommunityConstants.CODE_GONE || code == CODE_POST_OFFLINE_LEGACY
                || status == CommunityConstants.CODE_GONE) {
            return new BusinessException(GatewayErrorCode.POST_OFFLINE, ex.getMessage(), "", ex);
        }
        log.warn("community-post Feign 异常 op={} status={} code={}", opName, status, code);
        return new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                "post " + opName + " http=" + status, "upstream_unavailable", ex);
    }

    private static boolean isPostNotFoundOrOffline(BusinessException ex) {
        return ex.getErrorCode() == GatewayErrorCode.POST_OFFLINE
                || ex.getErrorCode() == GatewayErrorCode.POST_NOT_FOUND
                || ex.getCode() == CommunityConstants.CODE_GONE
                || ex.getCode() == CommunityConstants.CODE_NOT_FOUND;
    }

    /**
     * 点赞/取消点赞下游调用结果快照。
     */
    public record ToggleLikeOutcome(
            boolean success,
            boolean isLiked,
            boolean changed,
            int displayLikeCount,
            boolean postOffline,
            int status
    ) {
    }
}
