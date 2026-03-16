package com.echofeed.api.post.client;

import com.echofeed.api.post.dto.clue.ClueSubmitResponse;
import com.echofeed.api.post.dto.clue.SubmitClueRequest;
import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.post.BatchLikeStatusResponse;
import com.echofeed.api.post.dto.post.BatchPostDetailRequest;
import com.echofeed.api.post.dto.post.LikePostRequest;
import com.echofeed.api.post.dto.post.LikeResultDTO;
import com.echofeed.api.post.dto.post.ListAllPostsRequest;
import com.echofeed.api.post.dto.post.PostActionRequest;
import com.echofeed.api.post.dto.post.PostDetailBatchResponse;
import com.echofeed.api.post.dto.post.PostIdListResponse;
import com.echofeed.api.post.dto.tag.TagNamesResponse;
import com.echofeed.api.post.dto.tag.TagTreeRequest;
import com.echofeed.api.post.dto.tag.TagTreeResponse;
import jakarta.validation.Valid;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 帖子核心查询、点赞、标签与投稿线索 OpenFeign 契约接口（常规超时档位，{@code contextId = "communityPostClient"}）。
 */
@FeignClient(name = "community-post", contextId = "communityPostClient")
public interface CommunityPostFeignClient {

    /**
     * 批量查询帖子公开详情（聚合个性化点赞态与作者白名单视图）。
     *
     * @param request 批量帖子 ID 与可选用户参数
     * @return 帖子详情列表
     */
    @PostMapping("/api/v1/posts/batch-detail")
    PostApiResponse<PostDetailBatchResponse> batchGetPostDetails(
            @RequestBody @Valid BatchPostDetailRequest request
    );

    /**
     * 拉取全量已发布帖子 ID（用于内容池故障时的降级兜底）。
     *
     * @param request 拉取条数上限参数
     * @return 已发布帖子 ID 列表
     */
    @PostMapping("/api/v1/posts/all")
    PostApiResponse<PostIdListResponse> getAllPostIds(
            @RequestBody @Valid ListAllPostsRequest request
    );

    /**
     * 对指定帖子执行点赞操作。
     *
     * @param request 点赞请求参数
     * @return 点赞结果与最新展示点赞数
     */
    @PostMapping("/api/v1/posts/like")
    PostApiResponse<LikeResultDTO> likePost(
            @RequestBody @Valid LikePostRequest request
    );

    /**
     * 对指定帖子执行取消点赞操作。
     *
     * @param request 取消点赞请求参数
     * @return 取消点赞结果与最新展示点赞数
     */
    @PostMapping("/api/v1/posts/unlike")
    PostApiResponse<LikeResultDTO> unlikePost(
            @RequestBody @Valid PostActionRequest request
    );

    /**
     * 批量查询用户对多个帖子的点赞状态。
     *
     * @param request 批量帖子 ID 与可选用户 ID
     * @return 帖子 ID 字符串到布尔点赞状态的映射
     */
    @PostMapping("/api/v1/posts/like-status")
    PostApiResponse<BatchLikeStatusResponse> batchCheckLiked(
            @RequestBody @Valid BatchPostDetailRequest request
    );

    /**
     * 按投放受众频道查询标签分类树（POST 端点）。
     *
     * @param request 可选投放受众过滤参数
     * @return 标签分类树列表
     */
    @PostMapping("/api/v1/posts/tags-tree")
    PostApiResponse<TagTreeResponse> getTagsTree(
            @RequestBody(required = false) @Valid TagTreeRequest request
    );

    /**
     * 按投放受众频道查询标签分类树（GET 端点）。
     *
     * @param targetAudience 可选投放受众频道（1=discover，2=featured）
     * @return 标签分类树列表
     */
    @GetMapping("/api/v1/tags/tree")
    PostApiResponse<TagTreeResponse> listTags(
            @RequestParam(value = "target_audience", required = false) Integer targetAudience
    );

    /**
     * 按逗号分隔标签 ID 批量查询标签名称映射。
     *
     * @param ids 逗号分隔的标签 ID 字符串
     * @return 标签 ID 字符串到标签名称的映射
     */
    @GetMapping("/api/v1/tags/names")
    PostApiResponse<TagNamesResponse> getTagNames(
            @RequestParam(value = "ids", required = false) String ids
    );

    /**
     * 提交社区投稿线索。
     *
     * @param request 线索投稿请求体
     * @return 线索提交回执与匿名态确认
     */
    @PostMapping("/api/v1/clues")
    PostApiResponse<ClueSubmitResponse> submitClue(
            @RequestBody @Valid SubmitClueRequest request
    );
}
