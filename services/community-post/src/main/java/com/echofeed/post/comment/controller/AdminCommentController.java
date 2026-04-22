package com.echofeed.post.comment.controller;

import com.echofeed.api.post.response.CommentResponse;
import io.github.kuebyte.base.security.web.CurrentUser;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.post.comment.dto.AdminCommentActionReqDTO;
import com.echofeed.post.comment.dto.AdminCommentDetailReqDTO;
import com.echofeed.post.comment.dto.AdminCommentOperationsReqDTO;
import com.echofeed.post.comment.dto.AdminManageListReqDTO;
import com.echofeed.post.comment.dto.EmptyCommentReqDTO;
import com.echofeed.post.comment.dto.PinCommentReqDTO;
import com.echofeed.post.comment.dto.UpdatePostCommentSettingReqDTO;
import com.echofeed.post.comment.dto.UpdateSceneSettingReqDTO;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.enums.CommentScene;
import com.echofeed.post.comment.interceptor.CommentActorContext;
import com.echofeed.post.comment.interceptor.CommentAdminAuth;
import com.echofeed.post.comment.service.AdminCommentService;
import com.echofeed.post.comment.util.CommentResponses;
import com.echofeed.post.comment.vo.AdminCommentDetailVO;
import com.echofeed.post.comment.vo.AdminManagePageVO;
import com.echofeed.post.comment.vo.AdminMutationVO;
import com.echofeed.post.comment.vo.AdminOperationPageVO;
import com.echofeed.post.comment.vo.CommentAdminPageVO;
import com.echofeed.post.comment.vo.CommentPinnedVO;
import com.echofeed.post.comment.vo.PostSettingMutationVO;
import com.echofeed.post.comment.vo.SceneSettingMutationVO;
import com.echofeed.post.comment.vo.SceneSettingVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 评论管理后台控制器（严格保持 15 条冻结路由路径、HTTP 方法与 {@link CommentResponse} 响应信封）。
 */
@SuppressWarnings({"deprecation", "removal"})
@RestController
@RequiredArgsConstructor
public class AdminCommentController {

    private final AdminCommentService adminCommentService;

    // ==================== 帖子级管理端点（3 个） ====================

    /**
     * 1. 帖子级置顶或取消置顶评论（通过 {@code JsonNullable<Long>} 精准区分键缺失与显式 {@code null}）。
     */
    @PutMapping("/api/admin/v1/community/posts/comment-pin")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_PIN, postScoped = true)
    public CommentResponse<CommentPinnedVO> pinComment(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid PinCommentReqDTO req
    ) {
        CommentPinnedVO data = adminCommentService.pinComment(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 2. 管理端查询单帖评论分页列表。
     */
    @GetMapping("/api/admin/v1/community/posts/comments")
    @CommentAdminAuth(
            operation = CommentOperationType.ADMIN_POST_COMMENTS,
            postScoped = true,
            allowedQueryParams = {"postId", "parentId", "cursor", "rankingContext"}
    )
    public CommentResponse<CommentAdminPageVO> listPostComments(
            @CurrentUser UserContext userContext,
            @RequestParam("postId") Long postId,
            @RequestParam(name = "parentId", required = false) Long parentId,
            @RequestParam(name = "cursor", required = false, defaultValue = "") String cursor,
            @RequestParam(name = "rankingContext", required = false, defaultValue = "") String rankingContext
    ) {
        if (postId == null || postId <= 0L || (parentId != null && parentId < 0L)) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        CommentAdminPageVO data = adminCommentService.listPostComments(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                postId,
                parentId != null ? parentId : 0L,
                cursor,
                rankingContext
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 3. 更新精选频道单帖评论开关。
     */
    @PostMapping("/api/admin/v1/community/posts/comment-setting/update")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_POST_SETTING_UPDATE, scene = CommentScene.FEATURED)
    public CommentResponse<PostSettingMutationVO> updatePostCommentSetting(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid UpdatePostCommentSettingReqDTO req
    ) {
        PostSettingMutationVO data = adminCommentService.updatePostCommentSetting(
                CommentActorContext.requireActor(),
                CommentScene.FEATURED,
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    // ==================== 主发现流评论管理端点（6 个） ====================

    /**
     * 4. 分页查询主发现流管理评论列表。
     */
    @PostMapping("/api/admin/v1/community/comments/list")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_MANAGE_LIST, scene = CommentScene.DISCOVER)
    public CommentResponse<AdminManagePageVO> listDiscoverComments(
            @CurrentUser UserContext userContext,
            @RequestBody(required = false) @Valid AdminManageListReqDTO req
    ) {
        AdminManagePageVO data = adminCommentService.listManageComments(
                CommentActorContext.requireActor(),
                CommentScene.DISCOVER,
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 5. 查询主发现流评论详情（含审核记录与最近管理操作记录）。
     */
    @PostMapping("/api/admin/v1/community/comments/detail")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_DETAIL, scene = CommentScene.DISCOVER)
    public CommentResponse<AdminCommentDetailVO> getDiscoverCommentDetail(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid AdminCommentDetailReqDTO req
    ) {
        AdminCommentDetailVO data = adminCommentService.getCommentDetail(
                CommentActorContext.requireActor(),
                CommentScene.DISCOVER,
                req.getCommentId()
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 6. 执行主发现流评论治理动作（pin / unpin）。
     */
    @PostMapping("/api/admin/v1/community/comments/action")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_ACTION, scene = CommentScene.DISCOVER)
    public CommentResponse<AdminMutationVO> executeDiscoverCommentAction(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid AdminCommentActionReqDTO req
    ) {
        AdminMutationVO data = adminCommentService.executeCommentAction(
                CommentActorContext.requireActor(),
                CommentScene.DISCOVER,
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 7. 分页查询主发现流单条评论管理操作日志。
     */
    @PostMapping("/api/admin/v1/community/comments/operations")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_OPERATIONS, scene = CommentScene.DISCOVER)
    public CommentResponse<AdminOperationPageVO> listDiscoverCommentOperations(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid AdminCommentOperationsReqDTO req
    ) {
        AdminOperationPageVO data = adminCommentService.listCommentOperations(
                CommentActorContext.requireActor(),
                CommentScene.DISCOVER,
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 8. 查询主发现流频道评论配置。
     */
    @PostMapping("/api/admin/v1/community/comments/scene-setting")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_SCENE_SETTING, scene = CommentScene.DISCOVER)
    public CommentResponse<SceneSettingVO> getDiscoverSceneSetting(
            @CurrentUser UserContext userContext,
            @RequestBody(required = false) @Valid EmptyCommentReqDTO req
    ) {
        SceneSettingVO data = adminCommentService.getSceneSetting(
                CommentActorContext.requireActor(),
                CommentScene.DISCOVER
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 9. 更新主发现流频道评论开关与匿名开关。
     */
    @PostMapping("/api/admin/v1/community/comments/scene-setting/update")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_SCENE_SETTING_UPDATE, scene = CommentScene.DISCOVER)
    public CommentResponse<SceneSettingMutationVO> updateDiscoverSceneSetting(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid UpdateSceneSettingReqDTO req
    ) {
        SceneSettingMutationVO data = adminCommentService.updateSceneSetting(
                CommentActorContext.requireActor(),
                CommentScene.DISCOVER,
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    // ==================== 精选频道评论管理端点（6 个） ====================

    /**
     * 10. 分页查询精选频道管理评论列表。
     */
    @PostMapping("/api/admin/v1/community/featured-comments/list")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_MANAGE_LIST, scene = CommentScene.FEATURED)
    public CommentResponse<AdminManagePageVO> listFeaturedComments(
            @CurrentUser UserContext userContext,
            @RequestBody(required = false) @Valid AdminManageListReqDTO req
    ) {
        AdminManagePageVO data = adminCommentService.listManageComments(
                CommentActorContext.requireActor(),
                CommentScene.FEATURED,
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 11. 查询精选频道评论详情（含审核记录与最近管理操作记录）。
     */
    @PostMapping("/api/admin/v1/community/featured-comments/detail")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_DETAIL, scene = CommentScene.FEATURED)
    public CommentResponse<AdminCommentDetailVO> getFeaturedCommentDetail(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid AdminCommentDetailReqDTO req
    ) {
        AdminCommentDetailVO data = adminCommentService.getCommentDetail(
                CommentActorContext.requireActor(),
                CommentScene.FEATURED,
                req.getCommentId()
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 12. 执行精选频道评论治理动作（select / notSelect / unselect / riskDelete / restore）。
     */
    @PostMapping("/api/admin/v1/community/featured-comments/action")
    @CommentAdminAuth(operation = CommentOperationType.FEATURED_ADMIN_ACTION, scene = CommentScene.FEATURED)
    public CommentResponse<AdminMutationVO> executeFeaturedCommentAction(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid AdminCommentActionReqDTO req
    ) {
        AdminMutationVO data = adminCommentService.executeCommentAction(
                CommentActorContext.requireActor(),
                CommentScene.FEATURED,
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 13. 分页查询精选频道单条评论管理操作日志。
     */
    @PostMapping("/api/admin/v1/community/featured-comments/operations")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_OPERATIONS, scene = CommentScene.FEATURED)
    public CommentResponse<AdminOperationPageVO> listFeaturedCommentOperations(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid AdminCommentOperationsReqDTO req
    ) {
        AdminOperationPageVO data = adminCommentService.listCommentOperations(
                CommentActorContext.requireActor(),
                CommentScene.FEATURED,
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 14. 查询精选频道评论配置。
     */
    @PostMapping("/api/admin/v1/community/featured-comments/scene-setting")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_SCENE_SETTING, scene = CommentScene.FEATURED)
    public CommentResponse<SceneSettingVO> getFeaturedSceneSetting(
            @CurrentUser UserContext userContext,
            @RequestBody(required = false) @Valid EmptyCommentReqDTO req
    ) {
        SceneSettingVO data = adminCommentService.getSceneSetting(
                CommentActorContext.requireActor(),
                CommentScene.FEATURED
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 15. 更新精选频道评论开关（严禁传入 {@code newAnonymousEnabled}）。
     */
    @PostMapping("/api/admin/v1/community/featured-comments/scene-setting/update")
    @CommentAdminAuth(operation = CommentOperationType.ADMIN_SCENE_SETTING_UPDATE, scene = CommentScene.FEATURED)
    public CommentResponse<SceneSettingMutationVO> updateFeaturedSceneSetting(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid UpdateSceneSettingReqDTO req
    ) {
        SceneSettingMutationVO data = adminCommentService.updateSceneSetting(
                CommentActorContext.requireActor(),
                CommentScene.FEATURED,
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }
}
