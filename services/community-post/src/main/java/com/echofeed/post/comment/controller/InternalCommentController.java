package com.echofeed.post.comment.controller;

import com.echofeed.api.post.response.CommentResponse;
import io.github.kuebyte.base.security.web.CurrentUser;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.dto.CommentSummaryReqDTO;
import com.echofeed.post.comment.dto.CreateCommentReqDTO;
import com.echofeed.post.comment.dto.DeleteCommentReqDTO;
import com.echofeed.post.comment.dto.EmptyCommentReqDTO;
import com.echofeed.post.comment.dto.LikeCommentReqDTO;
import com.echofeed.post.comment.dto.MarkRemindersReadReqDTO;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.interceptor.CommentActorContext;
import com.echofeed.post.comment.interceptor.CommentUserAuth;
import com.echofeed.post.comment.service.CommentCommandService;
import com.echofeed.post.comment.service.CommentQueryService;
import com.echofeed.post.comment.service.CommentReminderService;
import com.echofeed.post.comment.util.CommentResponses;
import com.echofeed.post.comment.vo.CommentCreatedVO;
import com.echofeed.post.comment.vo.CommentDeletedVO;
import com.echofeed.post.comment.vo.CommentLikedVO;
import com.echofeed.post.comment.vo.CommentListPayloadVO;
import com.echofeed.post.comment.vo.CommentLocateVO;
import com.echofeed.post.comment.vo.CommentPageVO;
import com.echofeed.post.comment.vo.CommentReadAllVO;
import com.echofeed.post.comment.vo.CommentReadVO;
import com.echofeed.post.comment.vo.CommentReminderPageVO;
import com.echofeed.post.comment.vo.CommentSummaryVO;
import com.echofeed.post.comment.vo.CommentUnreadVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部网关 C 端评论与站内互动提醒控制器（严格保持 11 条冻结路由路径、HTTP 方法与 {@link CommentResponse} 响应信封）。
 */
@SuppressWarnings({"deprecation", "removal"})
@RestController
@RequiredArgsConstructor
public class InternalCommentController {

    private final CommentCommandService commandService;
    private final CommentQueryService queryService;
    private final CommentReminderService reminderService;

    /**
     * 1. 发布评论或回复（支持 discover 与 featured 场景）。
     */
    @PostMapping("/internal/v1/community/comments")
    @CommentUserAuth(operation = CommentOperationType.CREATE)
    public CommentResponse<CommentCreatedVO> createComment(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid CreateCommentReqDTO req
    ) {
        CommentCreatedVO data = commandService.createComment(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                req,
                CommentActorContext.currentDeadline()
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 2. 查询单帖评论列表（discover 返回游标分页，featured 返回附带摘要与头像 URL 的精选列表）。
     */
    @GetMapping("/internal/v1/community/comments")
    @CommentUserAuth(
            operation = CommentOperationType.LIST,
            allowedQueryParams = {"postId", "cursor", "rankingContext"}
    )
    public CommentResponse<CommentListPayloadVO> listComments(
            @CurrentUser UserContext userContext,
            @RequestParam("postId") Long postId,
            @RequestParam(name = "cursor", required = false, defaultValue = "") String cursor,
            @RequestParam(name = "rankingContext", required = false, defaultValue = "") String rankingContext
    ) {
        requirePositiveId(postId);
        CommentListPayloadVO data = queryService.listComments(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                postId,
                cursor,
                rankingContext
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 3. 查询主发现流二级楼中楼回复列表。
     */
    @GetMapping("/internal/v1/community/comments/replies")
    @CommentUserAuth(
            operation = CommentOperationType.REPLIES,
            allowedQueryParams = {"commentId", "cursor", "rankingContext", "pageSize"}
    )
    public CommentResponse<CommentPageVO> listReplies(
            @CurrentUser UserContext userContext,
            @RequestParam("commentId") Long commentId,
            @RequestParam(name = "cursor", required = false, defaultValue = "") String cursor,
            @RequestParam(name = "rankingContext", required = false, defaultValue = "") String rankingContext,
            @RequestParam(name = "pageSize", required = false) Integer pageSize
    ) {
        requirePositiveId(commentId);
        int resolvedPageSize = 0;
        if (pageSize != null) {
            if (pageSize < 1 || pageSize > CommentConstants.MAX_REPLY_PAGE_SIZE) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
            resolvedPageSize = pageSize;
        }
        CommentPageVO data = queryService.listReplies(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                commentId,
                cursor,
                rankingContext,
                resolvedPageSize
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 4. 删除本人评论。
     */
    @PostMapping("/internal/v1/community/comments/delete")
    @CommentUserAuth(operation = CommentOperationType.DELETE)
    public CommentResponse<CommentDeletedVO> deleteComment(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid DeleteCommentReqDTO req
    ) {
        CommentDeletedVO data = commandService.deleteComment(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 5. 点赞或取消点赞评论。
     */
    @PostMapping("/internal/v1/community/comments/like")
    @CommentUserAuth(operation = CommentOperationType.LIKE)
    public CommentResponse<CommentLikedVO> likeComment(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid LikeCommentReqDTO req
    ) {
        CommentLikedVO data = commandService.likeComment(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                req
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 6. 精准定位单条评论上下文窗口。
     */
    @GetMapping("/internal/v1/community/comments/locate")
    @CommentUserAuth(
            operation = CommentOperationType.LOCATE,
            allowedQueryParams = {"postId", "commentId"}
    )
    public CommentResponse<CommentLocateVO> locateComment(
            @CurrentUser UserContext userContext,
            @RequestParam("postId") Long postId,
            @RequestParam("commentId") Long commentId
    ) {
        requirePositiveId(postId);
        requirePositiveId(commentId);
        CommentLocateVO data = queryService.locateComment(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                postId,
                commentId
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 7. 批量查询多篇帖子评论统计摘要。
     */
    @PostMapping("/internal/v1/community/comments/summary")
    @CommentUserAuth(operation = CommentOperationType.SUMMARY)
    public CommentResponse<CommentSummaryVO> getCommentSummary(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid CommentSummaryReqDTO req
    ) {
        CommentSummaryVO data = queryService.getCommentSummary(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                req.getPostIds()
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 8. 分页查询当前用户站内互动提醒列表。
     */
    @GetMapping("/internal/v1/community/interaction-reminders")
    @CommentUserAuth(
            operation = CommentOperationType.REMINDERS,
            allowedQueryParams = {"cursor"}
    )
    public CommentResponse<CommentReminderPageVO> listReminders(
            @CurrentUser UserContext userContext,
            @RequestParam(name = "cursor", required = false, defaultValue = "") String cursor
    ) {
        CommentReminderPageVO data = reminderService.listReminders(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                cursor
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 9. 查询当前用户未读互动提醒数。
     */
    @GetMapping("/internal/v1/community/interaction-reminders/unread-count")
    @CommentUserAuth(operation = CommentOperationType.UNREAD_COUNT)
    public CommentResponse<CommentUnreadVO> getUnreadCount(@CurrentUser UserContext userContext) {
        CommentUnreadVO data = reminderService.getUnreadCount(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene()
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 10. 按 ID 批量标记站内互动提醒为已读。
     */
    @PostMapping("/internal/v1/community/interaction-reminders/read")
    @CommentUserAuth(operation = CommentOperationType.MARK_READ)
    public CommentResponse<CommentReadVO> markRemindersRead(
            @CurrentUser UserContext userContext,
            @RequestBody @Valid MarkRemindersReadReqDTO req
    ) {
        CommentReadVO data = reminderService.markRemindersRead(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene(),
                req.getReminderIds()
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    /**
     * 11. 标记当前用户全部未读互动提醒为已读（兼容空请求体与空 JSON 对象）。
     */
    @PostMapping("/internal/v1/community/interaction-reminders/read-all")
    @CommentUserAuth(operation = CommentOperationType.MARK_ALL_READ)
    public CommentResponse<CommentReadAllVO> markAllRemindersRead(
            @CurrentUser UserContext userContext,
            @RequestBody(required = false) @Valid EmptyCommentReqDTO req
    ) {
        CommentReadAllVO data = reminderService.markAllRemindersRead(
                CommentActorContext.requireActor(),
                CommentActorContext.currentScene()
        );
        return CommentResponses.ok(data, CommentActorContext.currentRequestId());
    }

    private static void requirePositiveId(Long id) {
        if (id == null || id <= 0L) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
    }
}
