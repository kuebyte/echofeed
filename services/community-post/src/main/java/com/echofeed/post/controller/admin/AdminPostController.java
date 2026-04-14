package com.echofeed.post.controller.admin;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.post.common.AuthContext;
import com.echofeed.post.common.PostResponse;
import com.echofeed.post.dto.post.AdminCreatePostReqDTO;
import com.echofeed.post.dto.post.AdminPostListReqDTO;
import com.echofeed.post.dto.post.AdminUpdatePostReqDTO;
import com.echofeed.post.dto.post.BatchDictTreeReqDTO;
import com.echofeed.post.dto.post.PostDashboardReqDTO;
import com.echofeed.post.dto.post.PostDetailReqDTO;
import com.echofeed.post.dto.post.PostPinReqDTO;
import com.echofeed.post.dto.post.PostUnpinReqDTO;
import com.echofeed.post.dto.post.PostUnpublishReqDTO;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.interceptor.RequireAdmin;
import com.echofeed.post.service.DictService;
import com.echofeed.post.service.PostCommandService;
import com.echofeed.post.service.PostDashboardService;
import com.echofeed.post.service.PostPinService;
import com.echofeed.post.service.PostQueryService;
import com.echofeed.post.vo.common.PageListVO;
import com.echofeed.post.vo.common.SuccessVO;
import com.echofeed.post.vo.post.CreatePostVO;
import com.echofeed.post.vo.post.DashboardPostVO;
import com.echofeed.post.vo.post.DictItemVO;
import com.echofeed.post.vo.post.PinResultVO;
import com.echofeed.post.vo.post.PostDetailVO;
import com.echofeed.post.vo.post.PostStatsVO;
import com.echofeed.post.vo.post.PostSummaryVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 管理端帖子、置顶、看板与字典 HTTP 控制器（类级 {@link RequireAdmin} 强制校验管理员 JWT；
 * 完整保留 {@code /api/admin/v1/post/batch_dict_tree} 单数路径；全部采用强类型 DTO/VO 入参出参）。
 */
@RestController
@RequireAdmin
@RequiredArgsConstructor
public class AdminPostController {

    private final PostCommandService postCommandService;
    private final PostQueryService postQueryService;
    private final PostPinService postPinService;
    private final PostDashboardService postDashboardService;
    private final DictService dictService;

    @PostMapping("/api/admin/v1/posts")
    public PostResponse<CreatePostVO> create(
            @CurrentUser UserContext admin,
            @RequestHeader(value = AuthContext.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestHeader(value = AuthContext.HEADER_X_REQUEST_ID, required = false) String requestId,
            @RequestBody @Valid AdminCreatePostReqDTO req
    ) {
        CreatePostVO res = postCommandService.createAdminPost(
                req,
                admin.getUserId(),
                idempotencyKey,
                requestId != null ? requestId.trim() : ""
        );
        return PostResponse.ok(res);
    }

    @PostMapping("/api/admin/v1/posts/list")
    public PostResponse<PageListVO<PostSummaryVO>> list(
            @RequestBody(required = false) @Valid AdminPostListReqDTO req
    ) {
        return PostResponse.ok(postQueryService.listAdminPosts(req));
    }

    @PostMapping("/api/admin/v1/posts/detail")
    public PostResponse<PostDetailVO> detail(@RequestBody @Valid PostDetailReqDTO req) {
        return PostResponse.ok(postQueryService.getAdminPostDetail(req.resolvedId()));
    }

    @PostMapping("/api/admin/v1/posts/update")
    public PostResponse<SuccessVO> update(
            @CurrentUser UserContext admin,
            @RequestBody @Valid AdminUpdatePostReqDTO req
    ) {
        long id = req.getId() != null ? req.getId() : 0L;
        if (id <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid id: must be a positive integer");
        }
        postCommandService.updateAdminPost(id, req, admin.getUserId());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/posts/delete")
    public PostResponse<SuccessVO> delete(
            @CurrentUser UserContext admin,
            @RequestBody @Valid PostDetailReqDTO req
    ) {
        postCommandService.deleteAdminPost(req.resolvedId(), admin.getUserId());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/posts/publish")
    public PostResponse<SuccessVO> publish(
            @CurrentUser UserContext admin,
            @RequestBody @Valid PostDetailReqDTO req
    ) {
        postCommandService.publishPost(req.resolvedId(), admin.getUserId());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/posts/unpublish")
    public PostResponse<SuccessVO> unpublish(
            @CurrentUser UserContext admin,
            @RequestBody @Valid PostUnpublishReqDTO req
    ) {
        postCommandService.unpublishPost(
                req.getId(),
                req.getReason(),
                req.getReasonNote(),
                admin.getUserId(),
                admin.getUsername()
        );
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/posts/pin")
    public PostResponse<PinResultVO> pin(
            @CurrentUser UserContext admin,
            @RequestBody @Valid PostPinReqDTO req
    ) {
        return PostResponse.ok(postPinService.pinPost(req, admin.getUserId()));
    }

    @PostMapping("/api/admin/v1/posts/unpin")
    public PostResponse<SuccessVO> unpin(
            @CurrentUser UserContext admin,
            @RequestBody @Valid PostUnpinReqDTO req
    ) {
        postPinService.unpinPost(req, admin.getUserId());
        return PostResponse.ok(SuccessVO.ok());
    }

    @PostMapping("/api/admin/v1/posts/stats")
    public PostResponse<PostStatsVO> stats(@RequestBody @Valid PostDetailReqDTO req) {
        return PostResponse.ok(postQueryService.getPostStats(req.resolvedId()));
    }

    @PostMapping("/api/admin/v1/post/batch_dict_tree")
    public PostResponse<Map<String, List<DictItemVO>>> batchDictTree(
            @RequestBody @Valid BatchDictTreeReqDTO req
    ) {
        return PostResponse.ok(dictService.batchGetDictTree(req.getMetaDictTypes()));
    }

    @PostMapping("/api/admin/v1/posts/dashboard")
    public PostResponse<PageListVO<DashboardPostVO>> dashboard(
            @RequestBody(required = false) @Valid PostDashboardReqDTO req
    ) {
        return PostResponse.ok(postDashboardService.getDashboard(req));
    }
}
