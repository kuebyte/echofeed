package com.echofeed.gateway.controller;

import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.common.SuccessResponse;
import com.echofeed.api.post.dto.post.CreatePostResponse;
import com.echofeed.api.post.dto.post.PostDetailDTO;
import com.echofeed.api.post.dto.template.TemplateGroupListResponse;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.gateway.dto.CreatePostReqDTO;
import com.echofeed.gateway.dto.TemplateGroupQueryDTO;
import com.echofeed.gateway.dto.UpdatePostReqDTO;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.service.PostService;
import com.echofeed.gateway.vo.BatchPostsVO;
import com.echofeed.gateway.vo.GatewayResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 帖子批量详情、单帖详情、C 端发帖/编辑/删帖及模板组查询控制器（全量强类型，零 Servlet API）。
 */
@RestController
@RequestMapping("/api/v1/community")
@RequiredArgsConstructor
public class PostController {

    private final PostService postService;

    /**
     * GET /api/v1/community/posts?postIds=1&postIds=2（兼容逗号分隔及旧参数 post_ids），支持游客与登录态。
     */
    @GetMapping("/posts")
    @GatewayAccess(auth = AuthMode.OPTIONAL, admission = true)
    public ResponseEntity<GatewayResponse<BatchPostsVO>> batchGet(
            @RequestParam(value = "postIds", required = false) List<String> postIds,
            @RequestParam(value = "post_ids", required = false) String legacyPostIds,
            @RequestParam(value = "scene", required = false) String scene,
            @CurrentUser(required = false) UserContext viewer
    ) {
        return GatewayResponses.ok(postService.batchGetPosts(postIds, legacyPostIds, scene, viewer));
    }

    /**
     * GET /api/v1/community/posts/{id}：查询单帖完整详情。
     */
    @GetMapping("/posts/{id}")
    @GatewayAccess(auth = AuthMode.OPTIONAL, admission = true)
    public ResponseEntity<PostApiResponse<PostDetailDTO>> getDetail(
            @PathVariable("id") String rawId,
            @CurrentUser(required = false) UserContext viewer
    ) {
        return ResponseEntity.ok(postService.getPostDetail(rawId, viewer));
    }

    /**
     * POST /api/v1/community/posts：C 端发布新帖（需登录，透传可选幂等键 X-Idempotency-Key）。
     */
    @PostMapping("/posts")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<PostApiResponse<CreatePostResponse>> create(
            @RequestBody @Valid CreatePostReqDTO request,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(postService.createOwnPost(request, idempotencyKey, user));
    }

    /**
     * PUT /api/v1/community/posts/{id}：C 端编辑自有帖子（需登录，路径参数 id 为权威目标帖子 ID）。
     */
    @PutMapping("/posts/{id}")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<PostApiResponse<SuccessResponse>> update(
            @PathVariable("id") String rawId,
            @RequestBody @Valid UpdatePostReqDTO request,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(postService.updateOwnPost(rawId, request, user));
    }

    /**
     * DELETE /api/v1/community/posts/{id}：C 端删除自有帖子（需登录）。
     */
    @DeleteMapping("/posts/{id}")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<PostApiResponse<SuccessResponse>> delete(
            @PathVariable("id") String rawId,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(postService.deleteOwnPost(rawId, user));
    }

    /**
     * GET /api/v1/community/template-groups：查询可用发帖封面模板组列表。
     */
    @GetMapping("/template-groups")
    @GatewayAccess(auth = AuthMode.OPTIONAL, admission = true)
    public ResponseEntity<PostApiResponse<TemplateGroupListResponse>> getTemplateGroupsGet(
            @RequestParam(value = "target_audience", required = false) String targetAudience,
            @CurrentUser(required = false) UserContext viewer
    ) {
        return ResponseEntity.ok(postService.getAvailableTemplateGroups(targetAudience, null, viewer));
    }

    /**
     * POST /api/v1/community/template-groups/available：查询可用发帖封面模板组列表（兼容 POST 入口）。
     */
    @PostMapping("/template-groups/available")
    @GatewayAccess(auth = AuthMode.OPTIONAL, admission = true)
    public ResponseEntity<PostApiResponse<TemplateGroupListResponse>> getTemplateGroupsPost(
            @RequestParam(value = "target_audience", required = false) String targetAudience,
            @RequestBody(required = false) @Valid TemplateGroupQueryDTO body,
            @CurrentUser(required = false) UserContext viewer
    ) {
        return ResponseEntity.ok(postService.getAvailableTemplateGroups(targetAudience, body, viewer));
    }
}
