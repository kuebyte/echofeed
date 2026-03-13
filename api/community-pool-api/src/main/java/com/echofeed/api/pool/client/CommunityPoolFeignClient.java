package com.echofeed.api.pool.client;

import com.echofeed.api.pool.dto.BatchForwardIndexRequest;
import com.echofeed.api.pool.dto.BrowseDurationResultDTO;
import com.echofeed.api.pool.dto.ClickedPostsResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.ExposureQueryRequest;
import com.echofeed.api.pool.dto.ExposureQueryResponse;
import com.echofeed.api.pool.dto.FeaturedForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.FeedRankRequestDTO;
import com.echofeed.api.pool.dto.FeedRankResponseDTO;
import com.echofeed.api.pool.dto.InvertedIndexResponse;
import com.echofeed.api.pool.dto.RecoveryRunRequestDTO;
import com.echofeed.api.pool.dto.RecoveryStatusResponseDTO;
import com.echofeed.api.pool.dto.RecoveryTriggerResponse;
import io.github.kuebyte.base.core.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 内容池服务声明式 OpenFeign 契约接口（服务名 {@code community-pool}，独立 {@code contextId = "communityPoolClient"}）。
 * <p>
 * 覆盖倒排索引召回、发现流/精选流强类型正排批量查询、用户曝光与点击历史查询、
 * 当日场景浏览时长校验、内部精排分页及数据恢复管理接口。
 */
@FeignClient(name = "community-pool", contextId = "communityPoolClient")
public interface CommunityPoolFeignClient {

    /**
     * 按场景或倒排索引名召回最多 {@code limit} 条候选帖子 ID。
     *
     * @param indexName 完整倒排索引 Redis Key（可选，如 {@code community:feed:inverted:discover}）
     * @param scene     场景名（可选，如 {@code discover} / {@code featured}）
     * @param limit     召回上限（1~200，可选）
     * @return 倒排召回帖子 ID 列表与索引总数
     */
    @GetMapping("/internal/v1/community/inverted-index")
    ApiResponse<InvertedIndexResponse> queryInvertedIndex(
            @RequestParam(value = "index_name", required = false) String indexName,
            @RequestParam(value = "scene", required = false) String scene,
            @RequestParam(value = "limit", required = false) Integer limit
    );

    /**
     * 批量查询发现流（{@code community_type=1}）强类型正排快照。
     *
     * @param request 批量正排查询请求
     * @return 发现流完整正排快照列表
     */
    @PostMapping("/internal/v1/community/forward-index/discover/batch")
    ApiResponse<DiscoverForwardIndexBatchResponse> batchGetDiscoverForwardIndex(
            @RequestBody @Valid BatchForwardIndexRequest request
    );

    /**
     * 批量查询精选流（{@code community_type=2}）强类型轻量正排快照。
     *
     * @param request 批量正排查询请求
     * @return 精选流轻量正排快照列表
     */
    @PostMapping("/internal/v1/community/forward-index/featured/batch")
    ApiResponse<FeaturedForwardIndexBatchResponse> batchGetFeaturedForwardIndex(
            @RequestBody @Valid BatchForwardIndexRequest request
    );

    /**
     * 批量查询指定用户对给定帖子列表的累计曝光次数。
     *
     * @param request 用户与帖子 ID 列表请求
     * @return 各帖子累计曝光计数
     */
    @PostMapping("/internal/v1/community/post/exposure")
    ApiResponse<ExposureQueryResponse> queryUserPostExposure(
            @RequestBody @Valid ExposureQueryRequest request
    );

    /**
     * 查询指定用户已点击过的帖子 ID 列表。
     *
     * @param userId 用户主键 ID
     * @return 用户已点击帖子 ID 列表
     */
    @GetMapping("/internal/v1/community/post/clicked")
    ApiResponse<ClickedPostsResponse> queryUserClickedPosts(
            @RequestParam("user_id") Long userId
    );

    /**
     * 校验用户当日在指定频道的浏览时长是否超限。
     *
     * @param userId 用户主键 ID
     * @param scene  频道场景（缺省 {@code featured}）
     * @return 浏览时长校验结果与剩余时长
     */
    @GetMapping("/internal/v1/community/browse-duration/validate")
    ApiResponse<BrowseDurationResultDTO> validateBrowseDuration(
            @RequestParam("user_id") Long userId,
            @RequestParam(value = "scene", required = false) String scene
    );

    /**
     * 调用内容池内部 Feed 多因子排序与会话去重分页接口。
     *
     * @param request 排序与会话分页参数
     * @return 排序分页结果
     */
    @PostMapping("/internal/v1/community/feed/rank")
    ApiResponse<FeedRankResponseDTO> rankFeed(
            @RequestBody @Valid FeedRankRequestDTO request
    );

    /**
     * 触发异步 PG -> Redis 索引数据恢复任务。
     *
     * @param request 恢复任务参数
     * @return 受理结果
     */
    @PostMapping("/internal/v1/community/recovery/run")
    ApiResponse<RecoveryTriggerResponse> triggerRecovery(
            @RequestBody @Valid RecoveryRunRequestDTO request
    );

    /**
     * 查询内容池数据恢复任务当前状态与最近一次执行统计。
     *
     * @return 恢复任务状态
     */
    @GetMapping("/internal/v1/community/recovery/status")
    ApiResponse<RecoveryStatusResponseDTO> getRecoveryStatus();
}
