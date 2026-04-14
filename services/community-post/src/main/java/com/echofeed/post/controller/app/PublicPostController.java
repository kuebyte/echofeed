package com.echofeed.post.controller.app;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.post.common.AuthContext;
import com.echofeed.post.common.FlexibleIdParser;
import com.echofeed.post.common.PostResponse;
import com.echofeed.post.dto.post.CreateOwnPostReqDTO;
import com.echofeed.post.dto.post.PostBatchDetailReqDTO;
import com.echofeed.post.dto.post.PostDetailReqDTO;
import com.echofeed.post.dto.post.PostLikeReqDTO;
import com.echofeed.post.dto.post.PostListAllReqDTO;
import com.echofeed.post.dto.post.UpdateOwnPostReqDTO;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.interceptor.OptionalUser;
import com.echofeed.post.interceptor.RequireLikeAuth;
import com.echofeed.post.interceptor.RequireUser;
import com.echofeed.post.service.PostCommandService;
import com.echofeed.post.service.PostLikeService;
import com.echofeed.post.service.PostQueryService;
import com.echofeed.post.vo.common.ListVO;
import com.echofeed.post.vo.common.SuccessVO;
import com.echofeed.post.vo.post.CreatePostVO;
import com.echofeed.post.vo.post.LikeResultVO;
import com.echofeed.post.vo.post.LikeStatusMapVO;
import com.echofeed.post.vo.post.PostDetailVO;
import com.echofeed.post.vo.post.PostIdItemVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * C 端帖子读/点赞/发帖/编辑/删除控制器（支持全部既有路由与 RESTful 别名；零 Servlet API / 零弱类型 Map）。
 */
@RestController
@RequiredArgsConstructor
public class PublicPostController {

    private final PostCommandService postCommandService;
    private final PostQueryService postQueryService;
    private final PostLikeService postLikeService;

    // ==================== 公开读接口 ====================

    @OptionalUser
    @GetMapping("/api/v1/posts/detail")
    public PostResponse<PostDetailVO> getDetail(
            @CurrentUser(required = false) UserContext user,
            @RequestParam(value = "id", required = false) String idParam,
            @RequestParam(value = "post_id", required = false) String postIdParam,
            @RequestParam(value = "user_id", required = false) String userIdParam
    ) {
        long targetId = FlexibleIdParser.parsePositiveOrZero(
                (idParam != null && !idParam.isBlank()) ? idParam : postIdParam);
        if (targetId <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid id: must be a positive integer");
        }
        long queryUserId = 0L;
        if (userIdParam != null && !userIdParam.isBlank()) {
            queryUserId = FlexibleIdParser.parsePositiveOrZero(userIdParam);
            if (queryUserId < 0L) {
                throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid user_id: must be a non-negative integer");
            }
        }
        return resolveDetail(user, targetId, queryUserId);
    }

    @OptionalUser
    @PostMapping("/api/v1/posts/detail")
    public PostResponse<PostDetailVO> postDetail(
            @CurrentUser(required = false) UserContext user,
            @RequestBody @Valid PostDetailReqDTO req
    ) {
        long bodyUserId = (req.getUserId() != null && req.getUserId() > 0L) ? req.getUserId() : 0L;
        return resolveDetail(user, req.resolvedId(), bodyUserId);
    }

    @OptionalUser
    @PostMapping("/api/v1/posts/batch-detail")
    public PostResponse<ListVO<PostDetailVO>> batchDetail(
            @CurrentUser(required = false) UserContext user,
            @RequestBody @Valid PostBatchDetailReqDTO req
    ) {
        long verifiedUid = resolveUserId(user);
        long likeUid = verifiedUid > 0L
                ? verifiedUid
                : (req.getUserId() != null && req.getUserId() > 0L ? req.getUserId() : 0L);
        List<PostDetailVO> list = postQueryService.batchGetPublicPostDetails(req.getPostIds(), likeUid, verifiedUid);
        return PostResponse.ok(ListVO.of(list));
    }

    @PostMapping("/api/v1/posts/all")
    public PostResponse<ListVO<PostIdItemVO>> listAll(
            @RequestBody(required = false) @Valid PostListAllReqDTO req
    ) {
        int limit = req != null ? req.getLimit() : 0;
        if (limit <= 0) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid limit: must be a positive integer");
        }
        return PostResponse.ok(ListVO.of(postQueryService.listAllPublishedIds(limit)));
    }

    // ==================== C 端点赞接口（安全收紧：仅认验签 JWT 或验签网关透传） ====================

    @RequireLikeAuth
    @PostMapping("/api/v1/posts/like")
    public PostResponse<LikeResultVO> like(
            @CurrentUser UserContext user,
            @RequestBody @Valid PostLikeReqDTO req
    ) {
        return PostResponse.ok(postLikeService.likePost(req.resolvedId(), user.getUserId(), req.getContentSource()));
    }

    @RequireLikeAuth
    @PostMapping("/api/v1/posts/unlike")
    public PostResponse<LikeResultVO> unlike(
            @CurrentUser UserContext user,
            @RequestBody @Valid PostDetailReqDTO req
    ) {
        return PostResponse.ok(postLikeService.unlikePost(req.resolvedId(), user.getUserId()));
    }

    @RequireLikeAuth
    @PostMapping("/api/v1/posts/like-status")
    public PostResponse<LikeStatusMapVO> likeStatus(
            @CurrentUser UserContext user,
            @RequestBody @Valid PostBatchDetailReqDTO req
    ) {
        return PostResponse.ok(postLikeService.batchLikeStatus(req.getPostIds(), user.getUserId()));
    }

    // ==================== C 端认证写接口（独立 DTO 隔离运营字段） ====================

    @RequireUser
    @PostMapping({"/api/v1/posts/create", "/api/v1/posts"})
    public PostResponse<CreatePostVO> createOwn(
            @CurrentUser UserContext user,
            @RequestHeader(value = AuthContext.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestHeader(value = AuthContext.HEADER_X_REQUEST_ID, required = false) String requestId,
            @RequestBody @Valid CreateOwnPostReqDTO req
    ) {
        long spaceId = user.getSpaceId() != null ? user.getSpaceId() : 0L;
        CreatePostVO created = postCommandService.createOwnPost(
                req,
                user.getUserId(),
                user.getRole(),
                spaceId,
                idempotencyKey,
                requestId != null ? requestId.trim() : ""
        );
        return PostResponse.ok(created);
    }

    @RequireUser
    @PostMapping("/api/v1/posts/update-own")
    public PostResponse<SuccessVO> updateOwn(
            @CurrentUser UserContext user,
            @RequestBody @Valid UpdateOwnPostReqDTO req
    ) {
        long id = req.getId() != null ? req.getId() : 0L;
        if (id <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid id: must be a positive integer");
        }
        postCommandService.updateOwnPost(id, req, user.getUserId(), user.getRole());
        return PostResponse.ok(SuccessVO.ok());
    }

    @RequireUser
    @PutMapping("/api/v1/posts/{id}")
    public PostResponse<SuccessVO> updateOwnRest(
            @CurrentUser UserContext user,
            @PathVariable("id") String rawId,
            @RequestBody @Valid UpdateOwnPostReqDTO req
    ) {
        long id = FlexibleIdParser.requirePositive(rawId, "id");
        postCommandService.updateOwnPost(id, req, user.getUserId(), user.getRole());
        return PostResponse.ok(SuccessVO.ok());
    }

    @RequireUser
    @PostMapping("/api/v1/posts/delete-own")
    public PostResponse<SuccessVO> deleteOwn(
            @CurrentUser UserContext user,
            @RequestBody @Valid PostDetailReqDTO req
    ) {
        postCommandService.deleteOwnPost(req.resolvedId(), user.getUserId(), user.getRole());
        return PostResponse.ok(SuccessVO.ok());
    }

    @RequireUser
    @DeleteMapping("/api/v1/posts/{id}")
    public PostResponse<SuccessVO> deleteOwnRest(
            @CurrentUser UserContext user,
            @PathVariable("id") String rawId
    ) {
        long id = FlexibleIdParser.requirePositive(rawId, "id");
        postCommandService.deleteOwnPost(id, user.getUserId(), user.getRole());
        return PostResponse.ok(SuccessVO.ok());
    }

    private PostResponse<PostDetailVO> resolveDetail(UserContext user, long targetId, long bodyUserId) {
        long verifiedUid = resolveUserId(user);
        long likeUid = verifiedUid > 0L ? verifiedUid : bodyUserId;
        return PostResponse.ok(postQueryService.getPublicPostDetail(targetId, likeUid, verifiedUid));
    }

    private static long resolveUserId(UserContext user) {
        return (user != null && user.isAuthenticated() && user.getUserId() != null && user.getUserId() > 0L)
                ? user.getUserId()
                : 0L;
    }
}
