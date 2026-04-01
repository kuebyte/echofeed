package com.echofeed.pool.controller;

import com.echofeed.api.pool.dto.BatchForwardIndexRequest;
import com.echofeed.api.pool.dto.BrowseDurationResultDTO;
import com.echofeed.api.pool.dto.ClickedPostsResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.ExposureItemDTO;
import com.echofeed.api.pool.dto.ExposureQueryRequest;
import com.echofeed.api.pool.dto.ExposureQueryResponse;
import com.echofeed.api.pool.dto.FeaturedForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.FeaturedForwardIndexItemDTO;
import com.echofeed.api.pool.dto.FeedRankRequestDTO;
import com.echofeed.api.pool.dto.FeedRankResponseDTO;
import com.echofeed.api.pool.dto.InvertedIndexResponse;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.service.FeedQueryService;
import com.echofeed.pool.service.FeedRankService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.List;

/**
 * 内容池内部 HTTP 查询与排序接口控制器（严格对齐 {@code feed-api/community-pool-api} 的 {@code CommunityPoolFeignClient}）。
 * <p>
 * 仅在 {@code all} 或 {@code api} Profile 下装配，统一返回 {@link ApiResponse}，
 * 校验异常与业务异常全部交由 {@code base-core-starter} 的 {@code GlobalExceptionHandler} 统一收口。
 */
@RestController
@RequestMapping("/internal/v1/community")
@ConditionalOnPoolRole(PoolRole.API)
@RequiredArgsConstructor
public class PoolQueryController {

    private final FeedQueryService queryService;
    private final FeedRankService rankService;

    /**
     * 倒排索引召回查询：按场景或完整倒排索引名召回最多 {@code limit} 条候选帖子 ID。
     */
    @GetMapping("/inverted-index")
    public ApiResponse<InvertedIndexResponse> queryInvertedIndex(
            @RequestParam(name = "index_name", required = false) String indexName,
            @RequestParam(name = "scene", required = false) String scene,
            @RequestParam(name = "limit", required = false, defaultValue = "20")
            @Min(value = 1, message = "limit must be between 1 and 200")
            @Max(value = 200, message = "limit must be between 1 and 200")
            Integer limit
    ) {
        String resolvedIndexName = queryService.resolveInvertedIndexName(indexName, scene);
        if (resolvedIndexName == null) {
            throw BusinessException.badRequest(
                    "index_name or scene must match a configured scene (e.g. community:feed:inverted:discover or community:feed:inverted:featured)"
            );
        }
        FeedQueryService.InvertedQueryResult result = queryService.queryInvertedIndex(resolvedIndexName, limit);
        List<Long> postIds = result.postIds() != null ? result.postIds() : Collections.emptyList();
        return ApiResponse.ok(InvertedIndexResponse.builder()
                .postIds(postIds)
                .total(result.total())
                .build());
    }

    /**
     * 强类型发现流（{@code community_type=1}）正排快照批量查询（对齐 {@code CommunityPoolFeignClient}）。
     */
    @PostMapping("/forward-index/discover/batch")
    public ApiResponse<DiscoverForwardIndexBatchResponse> batchGetDiscoverForwardIndex(
            @RequestBody @Valid BatchForwardIndexRequest request
    ) {
        List<DiscoverForwardIndexItemDTO> items = queryService.batchQueryDiscoverForwardIndex(request.getPostIds());
        return ApiResponse.ok(DiscoverForwardIndexBatchResponse.builder()
                .items(items)
                .build());
    }

    /**
     * 强类型精选流（{@code community_type=2}）轻量正排快照批量查询（对齐 {@code CommunityPoolFeignClient}）。
     */
    @PostMapping("/forward-index/featured/batch")
    public ApiResponse<FeaturedForwardIndexBatchResponse> batchGetFeaturedForwardIndex(
            @RequestBody @Valid BatchForwardIndexRequest request
    ) {
        List<FeaturedForwardIndexItemDTO> items = queryService.batchQueryFeaturedForwardIndex(request.getPostIds());
        return ApiResponse.ok(FeaturedForwardIndexBatchResponse.builder()
                .items(items)
                .build());
    }

    /**
     * 过渡期轻薄兼容端点（保留至网关 Phase R5 全面切换至双强类型正排接口后摘除）。
     */
    @PostMapping("/forward-index/batch")
    public ApiResponse<?> batchQueryForwardIndexCompat(
            @RequestBody @Valid BatchForwardIndexRequest request
    ) {
        int communityType = request.getCommunityType() != null ? request.getCommunityType() : 0;
        if (communityType == 0 && request.getScene() != null && !request.getScene().isBlank()) {
            int resolved = queryService.resolveCommunityTypeFromScene(request.getScene());
            if (resolved == 0) {
                throw BusinessException.badRequest("invalid scene");
            }
            communityType = resolved;
        }
        if (communityType == PoolConstants.COMMUNITY_TYPE_DISCOVER) {
            return batchGetDiscoverForwardIndex(request);
        }
        if (communityType == PoolConstants.COMMUNITY_TYPE_FEATURED) {
            return batchGetFeaturedForwardIndex(request);
        }
        throw BusinessException.badRequest("community_type must be 1 (discover) or 2 (featured), or provide a valid scene");
    }

    /**
     * 批量查询指定用户对给定帖子列表的累计曝光次数。
     */
    @PostMapping("/post/exposure")
    public ApiResponse<ExposureQueryResponse> queryExposure(
            @RequestBody @Valid ExposureQueryRequest request
    ) {
        List<ExposureItemDTO> items = queryService.queryExposure(request.getUserId(), request.getPostIds());
        return ApiResponse.ok(ExposureQueryResponse.builder()
                .items(items)
                .build());
    }

    /**
     * 查询指定用户已点击过的帖子 ID 列表。
     */
    @GetMapping("/post/clicked")
    public ApiResponse<ClickedPostsResponse> queryClicked(
            @RequestParam(name = "user_id")
            @Positive(message = "user_id must be a positive integer")
            Long userId
    ) {
        List<Long> postIds = queryService.queryClicked(userId);
        return ApiResponse.ok(ClickedPostsResponse.builder()
                .postIds(postIds != null ? postIds : Collections.emptyList())
                .build());
    }

    /**
     * 校验用户当日在指定频道的浏览时长是否超限。
     */
    @GetMapping("/browse-duration/validate")
    public ApiResponse<BrowseDurationResultDTO> validateBrowseDuration(
            @RequestParam(name = "user_id")
            @Positive(message = "user_id must be a positive integer")
            Long userId,
            @RequestParam(name = "scene", required = false) String sceneParam
    ) {
        String scene = (sceneParam == null || sceneParam.trim().isEmpty())
                ? PoolConstants.SCENE_FEATURED
                : sceneParam.trim();
        if (!queryService.validScenes().contains(scene)) {
            throw BusinessException.badRequest("invalid scene");
        }
        return ApiResponse.ok(queryService.validateBrowseDurationForScene(scene, userId));
    }

    /**
     * 内部 Feed 多因子排序与 Session 分页去重 POST 接口（对齐 {@code CommunityPoolFeignClient}）。
     */
    @PostMapping("/feed/rank")
    public ApiResponse<FeedRankResponseDTO> rankFeedPost(
            @RequestBody @Valid FeedRankRequestDTO request
    ) {
        return ApiResponse.ok(rankService.rankFeed(request));
    }

    /**
     * 内部 Feed 多因子排序与 Session 分页去重 GET 便捷端点。
     */
    @GetMapping("/feed")
    public ApiResponse<FeedRankResponseDTO> rankFeedGet(
            @RequestParam(name = "scene", required = false) String scene,
            @RequestParam(name = "user_id", required = false) Long userId,
            @RequestParam(name = "session_id", required = false) String sessionId,
            @RequestParam(name = "page_index", required = false, defaultValue = "0") @Min(0) int pageIndex,
            @RequestParam(name = "page_size", required = false, defaultValue = "20") @Min(1) @Max(200) int pageSize,
            @RequestParam(name = "candidate_limit", required = false, defaultValue = "200") @Min(1) @Max(2000) int candidateLimit,
            @RequestParam(name = "debug", required = false, defaultValue = "false") boolean debug
    ) {
        FeedRankRequestDTO req = FeedRankRequestDTO.builder()
                .scene(scene)
                .userId(userId)
                .sessionId(sessionId)
                .pageIndex(pageIndex)
                .pageSize(pageSize)
                .candidateLimit(candidateLimit)
                .debug(debug)
                .build();
        return ApiResponse.ok(rankService.rankFeed(req));
    }
}
