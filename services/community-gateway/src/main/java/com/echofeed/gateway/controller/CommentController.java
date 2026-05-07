package com.echofeed.gateway.controller;

import com.echofeed.api.post.dto.comment.CommentCreatedDTO;
import com.echofeed.api.post.dto.comment.CommentDeletedDTO;
import com.echofeed.api.post.dto.comment.CommentLikedDTO;
import com.echofeed.api.post.dto.comment.CommentListResponse;
import com.echofeed.api.post.dto.comment.CommentLocateResultDTO;
import com.echofeed.api.post.dto.comment.CommentPageDTO;
import com.echofeed.api.post.dto.comment.CommentReadAllResultDTO;
import com.echofeed.api.post.dto.comment.CommentReadResultDTO;
import com.echofeed.api.post.dto.comment.CommentReminderPageDTO;
import com.echofeed.api.post.dto.comment.CommentSummaryResponse;
import com.echofeed.api.post.dto.comment.CommentUnreadCountDTO;
import com.echofeed.api.post.dto.common.CommentApiResponse;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.gateway.dto.CommentSummaryReqDTO;
import com.echofeed.gateway.dto.CreateCommentReqDTO;
import com.echofeed.gateway.dto.DeleteCommentReqDTO;
import com.echofeed.gateway.dto.LikeCommentReqDTO;
import com.echofeed.gateway.dto.MarkRemindersReadReqDTO;
import com.echofeed.gateway.dto.ReadAllRemindersReqDTO;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.service.CommentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 评论与站内互动提醒控制器（11 个全强类型端点，零 Servlet API，零原始字节代理）：
 * <ul>
 *     <li>6 个评论读写/查询接口挂 {@code AuthMode.COMMENT + admission=true + commentGate=true}；</li>
 *     <li>4 个站内互动提醒接口显式声明 {@code commentGate=false}，消除拦截器路径前缀硬编码跳过；</li>
 *     <li>本人删评接口（{@code POST /comments/delete}）仅挂 {@code AuthMode.COMMENT}，不受频道门禁限制。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/community")
@RequiredArgsConstructor
public class CommentController {

    private final CommentService commentService;

    /**
     * 1. 发布评论或回复。
     */
    @PostMapping("/comments")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = true)
    public ResponseEntity<CommentApiResponse<CommentCreatedDTO>> createComment(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid CreateCommentReqDTO body,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.createComment(scene, body, user));
    }

    /**
     * 2. 分页查询帖子评论列表。
     */
    @GetMapping("/comments")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = true)
    public ResponseEntity<CommentApiResponse<CommentListResponse>> listComments(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestParam(value = "postId", required = false) String postId,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "rankingContext", required = false) String rankingContext,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.listComments(scene, postId, cursor, rankingContext, user));
    }

    /**
     * 3. 分页查询指定根评论的二级回复列表。
     */
    @GetMapping("/comments/replies")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = true)
    public ResponseEntity<CommentApiResponse<CommentPageDTO>> listReplies(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestParam(value = "commentId", required = false) String commentId,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "rankingContext", required = false) String rankingContext,
            @RequestParam(value = "pageSize", required = false) String pageSize,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.listReplies(scene, commentId, cursor, rankingContext, pageSize, user));
    }

    /**
     * 4. 评论点赞或取消点赞。
     */
    @PostMapping("/comments/like")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = true)
    public ResponseEntity<CommentApiResponse<CommentLikedDTO>> likeComment(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid LikeCommentReqDTO body,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.likeComment(scene, body, user));
    }

    /**
     * 5. 定位目标评论上下文窗口。
     */
    @GetMapping("/comments/locate")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = true)
    public ResponseEntity<CommentApiResponse<CommentLocateResultDTO>> locateComment(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestParam(value = "postId", required = false) String postId,
            @RequestParam(value = "commentId", required = false) String commentId,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.locateComment(scene, postId, commentId, user));
    }

    /**
     * 6. 批量查询多篇帖子评论摘要统计。
     */
    @PostMapping("/comments/summary")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = true)
    public ResponseEntity<CommentApiResponse<CommentSummaryResponse>> getCommentSummary(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid CommentSummaryReqDTO body,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.getCommentSummary(scene, body, user));
    }

    /**
     * 7. 分页查询当前用户站内互动提醒列表（显式免受评论开关门禁拦截）。
     */
    @GetMapping("/interaction-reminders")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = false)
    public ResponseEntity<CommentApiResponse<CommentReminderPageDTO>> listInteractionReminders(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestParam(value = "cursor", required = false) String cursor,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.listInteractionReminders(scene, cursor, user));
    }

    /**
     * 8. 查询当前用户未读互动提醒数（显式免受评论开关门禁拦截）。
     */
    @GetMapping("/interaction-reminders/unread-count")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = false)
    public ResponseEntity<CommentApiResponse<CommentUnreadCountDTO>> getUnreadReminderCount(
            @RequestParam(value = "scene", required = false) String scene,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.getUnreadReminderCount(scene, user));
    }

    /**
     * 9. 批量标记指定互动提醒为已读（显式免受评论开关门禁拦截）。
     */
    @PostMapping("/interaction-reminders/read")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = false)
    public ResponseEntity<CommentApiResponse<CommentReadResultDTO>> markRemindersRead(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid MarkRemindersReadReqDTO body,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.markRemindersRead(scene, body, user));
    }

    /**
     * 10. 将当前用户全部互动提醒标记为已读（显式免受评论开关门禁拦截）。
     */
    @PostMapping("/interaction-reminders/read-all")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = true, commentGate = false)
    public ResponseEntity<CommentApiResponse<CommentReadAllResultDTO>> markAllRemindersRead(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody(required = false) @Valid ReadAllRemindersReqDTO body,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.markAllRemindersRead(scene, body, user));
    }

    /**
     * 11. 删除本人发表的评论（仅挂 CommentAuth，显式绕过频道准入与评论开关门禁）。
     */
    @PostMapping("/comments/delete")
    @GatewayAccess(auth = AuthMode.COMMENT, admission = false, commentGate = false)
    public ResponseEntity<CommentApiResponse<CommentDeletedDTO>> deleteComment(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid DeleteCommentReqDTO body,
            @CurrentUser UserContext user
    ) {
        return ResponseEntity.ok(commentService.deleteComment(scene, body, user));
    }
}
