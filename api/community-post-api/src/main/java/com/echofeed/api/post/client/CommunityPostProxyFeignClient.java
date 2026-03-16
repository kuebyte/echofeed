package com.echofeed.api.post.client;

import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.common.SuccessResponse;
import com.echofeed.api.post.dto.post.CreateOwnPostRequest;
import com.echofeed.api.post.dto.post.CreatePostResponse;
import com.echofeed.api.post.dto.post.PostActionRequest;
import com.echofeed.api.post.dto.post.PostDetailDTO;
import com.echofeed.api.post.dto.post.UpdateOwnPostRequest;
import com.echofeed.api.post.dto.template.AvailableTemplateGroupsRequest;
import com.echofeed.api.post.dto.template.TemplateGroupListResponse;
import jakarta.validation.Valid;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * C 端发帖、编辑、删帖、单帖详情与模板组强类型透传 OpenFeign 契约接口（{@code contextId = "communityPostProxyClient"}）。
 */
@FeignClient(name = "community-post", contextId = "communityPostProxyClient")
public interface CommunityPostProxyFeignClient {

    /**
     * C 端创建自有帖子（支持可选幂等请求头 {@code X-Idempotency-Key}）。
     *
     * @param idempotencyKey 可选客户端幂等键
     * @param request        发帖请求体
     * @return 发帖结果（含 id/post_id/biz_post_id/created）
     */
    @PostMapping("/api/v1/posts/create")
    PostApiResponse<CreatePostResponse> createOwnPost(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody @Valid CreateOwnPostRequest request
    );

    /**
     * C 端编辑自有帖子。
     *
     * @param request 编辑帖子请求体（含必填目标帖子 id）
     * @return 操作成功回执
     */
    @PostMapping("/api/v1/posts/update-own")
    PostApiResponse<SuccessResponse> updateOwnPost(
            @RequestBody @Valid UpdateOwnPostRequest request
    );

    /**
     * C 端删除自有帖子。
     *
     * @param request 目标帖子 ID 请求体
     * @return 操作成功回执
     */
    @PostMapping("/api/v1/posts/delete-own")
    PostApiResponse<SuccessResponse> deleteOwnPost(
            @RequestBody @Valid PostActionRequest request
    );

    /**
     * 查询单帖完整公开详情。
     *
     * @param postId 帖子主键 ID
     * @param userId 可选查看用户 ID
     * @return 单帖详情
     */
    @GetMapping("/api/v1/posts/detail")
    PostApiResponse<PostDetailDTO> getPostDetail(
            @RequestParam("id") Long postId,
            @RequestParam(value = "user_id", required = false) Long userId
    );

    /**
     * 查询可用发帖封面模板组列表（POST 端点）。
     *
     * @param request 可选投放受众过滤请求体
     * @return 可用模板组列表
     */
    @PostMapping("/api/v1/template-groups/available")
    PostApiResponse<TemplateGroupListResponse> getAvailableTemplateGroups(
            @RequestBody(required = false) @Valid AvailableTemplateGroupsRequest request
    );

    /**
     * 查询可用发帖封面模板组列表（GET 端点）。
     *
     * @param targetAudience 可选投放受众编码（1=discover，2=featured）
     * @return 可用模板组列表
     */
    @GetMapping("/api/v1/template-groups")
    PostApiResponse<TemplateGroupListResponse> listAvailableTemplateGroups(
            @RequestParam(value = "target_audience", required = false) Integer targetAudience
    );
}
