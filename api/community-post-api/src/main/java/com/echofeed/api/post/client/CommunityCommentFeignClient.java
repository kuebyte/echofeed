package com.echofeed.api.post.client;

import com.echofeed.api.post.dto.comment.CommentCreatedDTO;
import com.echofeed.api.post.dto.comment.CommentDeletedDTO;
import com.echofeed.api.post.dto.comment.CommentLikedDTO;
import com.echofeed.api.post.dto.comment.CommentListResponse;
import com.echofeed.api.post.dto.comment.CommentLocateResultDTO;
import com.echofeed.api.post.dto.comment.CommentPageDTO;
import com.echofeed.api.post.dto.comment.CommentReadAllResultDTO;
import com.echofeed.api.post.dto.comment.CommentReadResultDTO;
import com.echofeed.api.post.dto.comment.CommentReminderPageDTO;
import com.echofeed.api.post.dto.comment.CommentSummaryRequest;
import com.echofeed.api.post.dto.comment.CommentSummaryResponse;
import com.echofeed.api.post.dto.comment.CommentUnreadCountDTO;
import com.echofeed.api.post.dto.comment.CreateCommentRequest;
import com.echofeed.api.post.dto.comment.DeleteCommentRequest;
import com.echofeed.api.post.dto.comment.EmptyCommentRequest;
import com.echofeed.api.post.dto.comment.LikeCommentRequest;
import com.echofeed.api.post.dto.comment.ListCommentsQuery;
import com.echofeed.api.post.dto.comment.ListRemindersQuery;
import com.echofeed.api.post.dto.comment.ListRepliesQuery;
import com.echofeed.api.post.dto.comment.LocateCommentQuery;
import com.echofeed.api.post.dto.comment.MarkRemindersReadRequest;
import com.echofeed.api.post.dto.common.CommentApiResponse;
import jakarta.validation.Valid;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.SpringQueryMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 评论与站内互动提醒内部 OpenFeign 契约接口（含三方审核 6.5s 超时档位，{@code contextId = "communityCommentClient"}）。
 * <p>
 * 完整声明 11 个强类型具名方法，一对一对齐 {@code /internal/v1/community/comments*}
 * 与 {@code /internal/v1/community/interaction-reminders*} 全部内部路由。
 */
@FeignClient(name = "community-post", contextId = "communityCommentClient")
public interface CommunityCommentFeignClient {

    /**
     * 1. 发布评论或回复（幂等键位于请求体 {@code clientRequestId} 中，不传递 {@code X-Idempotency-Key} 请求头）。
     *
     * @param scene   可选场景参数（discover / featured）
     * @param request 发评请求体
     * @return 发布结果或幂等重放回执
     */
    @PostMapping("/internal/v1/community/comments")
    CommentApiResponse<CommentCreatedDTO> createComment(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid CreateCommentRequest request
    );

    /**
     * 2. 分页查询帖子评论列表（兼容 discover 双向分页与 featured 单向分页载荷）。
     *
     * @param query 查询参数（scene / postId / cursor / rankingContext）
     * @return 评论列表分页响应
     */
    @GetMapping("/internal/v1/community/comments")
    CommentApiResponse<CommentListResponse> listComments(
            @SpringQueryMap @Valid ListCommentsQuery query
    );

    /**
     * 3. 分页查询指定根评论的二级回复列表。
     *
     * @param query 查询参数（scene / commentId / cursor / rankingContext / pageSize）
     * @return 二级回复分页响应
     */
    @GetMapping("/internal/v1/community/comments/replies")
    CommentApiResponse<CommentPageDTO> listReplies(
            @SpringQueryMap @Valid ListRepliesQuery query
    );

    /**
     * 4. 删除本人发表的评论。
     *
     * @param scene   可选场景参数
     * @param request 待删除评论 ID 请求体
     * @return 删除结果
     */
    @PostMapping("/internal/v1/community/comments/delete")
    CommentApiResponse<CommentDeletedDTO> deleteComment(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid DeleteCommentRequest request
    );

    /**
     * 5. 对评论执行点赞或取消点赞。
     *
     * @param scene   可选场景参数
     * @param request 点赞/取消点赞请求体
     * @return 点赞状态与最新点赞数
     */
    @PostMapping("/internal/v1/community/comments/like")
    CommentApiResponse<CommentLikedDTO> likeComment(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid LikeCommentRequest request
    );

    /**
     * 6. 精准定位目标评论在帖子评论树中的上下文窗口。
     *
     * @param query 定位查询参数（scene / postId / commentId）
     * @return 定位上下文窗口响应
     */
    @GetMapping("/internal/v1/community/comments/locate")
    CommentApiResponse<CommentLocateResultDTO> locateComment(
            @SpringQueryMap @Valid LocateCommentQuery query
    );

    /**
     * 7. 批量查询多篇帖子的评论摘要统计信息。
     *
     * @param scene   可选场景参数
     * @param request 帖子 ID 列表请求体
     * @return 批量评论摘要结果
     */
    @PostMapping("/internal/v1/community/comments/summary")
    CommentApiResponse<CommentSummaryResponse> getCommentSummary(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid CommentSummaryRequest request
    );

    /**
     * 8. 分页查询当前用户的站内互动提醒列表。
     *
     * @param query 查询参数（scene / cursor）
     * @return 互动提醒分页列表与未读数
     */
    @GetMapping("/internal/v1/community/interaction-reminders")
    CommentApiResponse<CommentReminderPageDTO> listInteractionReminders(
            @SpringQueryMap ListRemindersQuery query
    );

    /**
     * 9. 查询当前用户在指定场景下的未读互动提醒数。
     *
     * @param scene 可选场景参数
     * @return 未读提醒数
     */
    @GetMapping("/internal/v1/community/interaction-reminders/unread-count")
    CommentApiResponse<CommentUnreadCountDTO> getUnreadReminderCount(
            @RequestParam(value = "scene", required = false) String scene
    );

    /**
     * 10. 批量标记指定互动提醒为已读。
     *
     * @param scene   可选场景参数
     * @param request 提醒 ID 列表请求体
     * @return 已读变更统计与最新未读数
     */
    @PostMapping("/internal/v1/community/interaction-reminders/read")
    CommentApiResponse<CommentReadResultDTO> markRemindersRead(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid MarkRemindersReadRequest request
    );

    /**
     * 11. 将当前用户的全部互动提醒标记为已读。
     *
     * @param scene   可选场景参数
     * @param request 可选空对象请求体
     * @return 全部已读回执
     */
    @PostMapping("/internal/v1/community/interaction-reminders/read-all")
    CommentApiResponse<CommentReadAllResultDTO> markAllRemindersRead(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody(required = false) EmptyCommentRequest request
    );
}
