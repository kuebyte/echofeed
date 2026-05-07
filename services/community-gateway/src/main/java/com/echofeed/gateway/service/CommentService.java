package com.echofeed.gateway.service;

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
import com.echofeed.api.post.dto.comment.EmptyCommentRequest;
import com.echofeed.api.post.dto.comment.ListCommentsQuery;
import com.echofeed.api.post.dto.comment.ListRemindersQuery;
import com.echofeed.api.post.dto.comment.ListRepliesQuery;
import com.echofeed.api.post.dto.comment.LocateCommentQuery;
import com.echofeed.api.post.dto.common.CommentApiResponse;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.converter.GatewayPostDtoConverter;
import com.echofeed.gateway.dto.CommentSummaryReqDTO;
import com.echofeed.gateway.dto.CreateCommentReqDTO;
import com.echofeed.gateway.dto.DeleteCommentReqDTO;
import com.echofeed.gateway.dto.LikeCommentReqDTO;
import com.echofeed.gateway.dto.MarkRemindersReadReqDTO;
import com.echofeed.gateway.dto.ReadAllRemindersReqDTO;
import com.echofeed.gateway.exception.CommentGatewayException;
import com.echofeed.gateway.manager.CommentDownstreamManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

/**
 * 评论与站内互动提醒业务服务：
 * 提供 11 个强类型具名方法，完成登录态与场景校验、参数转换并委派 {@link CommentDownstreamManager} 调用声明式 OpenFeign 客户端。
 */
@Service
@RequiredArgsConstructor
public class CommentService {

    private static final Pattern POSITIVE_CANONICAL_DIGITS = Pattern.compile("^[1-9][0-9]*$");

    private final CommentDownstreamManager commentManager;
    private final GatewayPostDtoConverter dtoConverter;

    /**
     * 解析并严格校验评论场景参数（缺省 discover，仅允许 discover 或 featured）。
     */
    public static String resolveScene(String rawScene) {
        if (rawScene == null) {
            return CommunityConstants.SCENE_DISCOVER;
        }
        if (CommunityConstants.SCENE_DISCOVER.equals(rawScene) || CommunityConstants.SCENE_FEATURED.equals(rawScene)) {
            return rawScene;
        }
        throw CommentGatewayException.ofReason("invalid_scene");
    }

    /**
     * 1. 发布评论或回复。
     */
    public CommentApiResponse<CommentCreatedDTO> createComment(
            String rawScene,
            CreateCommentReqDTO req,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        if (req == null) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
        return commentManager.createComment(scene, dtoConverter.toCreateCommentRequest(req));
    }

    /**
     * 2. 分页查询帖子评论列表。
     */
    public CommentApiResponse<CommentListResponse> listComments(
            String rawScene,
            String rawPostId,
            String cursor,
            String rankingContext,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        Long postId = requirePositiveCanonicalId(rawPostId);
        ListCommentsQuery query = ListCommentsQuery.builder()
                .scene(scene)
                .postId(postId)
                .cursor(cursor)
                .rankingContext(rankingContext)
                .build();
        return commentManager.listComments(query);
    }

    /**
     * 3. 分页查询指定根评论的二级回复列表。
     */
    public CommentApiResponse<CommentPageDTO> listReplies(
            String rawScene,
            String rawCommentId,
            String cursor,
            String rankingContext,
            String rawPageSize,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        Long commentId = requirePositiveCanonicalId(rawCommentId);
        Integer pageSize = parseOptionalPositiveInt(rawPageSize);
        ListRepliesQuery query = ListRepliesQuery.builder()
                .scene(scene)
                .commentId(commentId)
                .cursor(cursor)
                .rankingContext(rankingContext)
                .pageSize(pageSize)
                .build();
        return commentManager.listReplies(query);
    }

    /**
     * 4. 评论点赞或取消点赞。
     */
    public CommentApiResponse<CommentLikedDTO> likeComment(
            String rawScene,
            LikeCommentReqDTO req,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        if (req == null) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
        return commentManager.likeComment(scene, dtoConverter.toLikeCommentRequest(req));
    }

    /**
     * 5. 定位目标评论上下文窗口。
     */
    public CommentApiResponse<CommentLocateResultDTO> locateComment(
            String rawScene,
            String rawPostId,
            String rawCommentId,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        Long postId = requirePositiveCanonicalId(rawPostId);
        Long commentId = requirePositiveCanonicalId(rawCommentId);
        LocateCommentQuery query = LocateCommentQuery.builder()
                .scene(scene)
                .postId(postId)
                .commentId(commentId)
                .build();
        return commentManager.locateComment(query);
    }

    /**
     * 6. 批量查询多篇帖子评论摘要统计。
     */
    public CommentApiResponse<CommentSummaryResponse> getCommentSummary(
            String rawScene,
            CommentSummaryReqDTO req,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        if (req == null) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
        return commentManager.getCommentSummary(scene, dtoConverter.toCommentSummaryRequest(req));
    }

    /**
     * 7. 删除本人发表的评论。
     */
    public CommentApiResponse<CommentDeletedDTO> deleteComment(
            String rawScene,
            DeleteCommentReqDTO req,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        if (req == null) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
        return commentManager.deleteComment(scene, dtoConverter.toDeleteCommentRequest(req));
    }

    /**
     * 8. 分页查询当前用户站内互动提醒列表。
     */
    public CommentApiResponse<CommentReminderPageDTO> listInteractionReminders(
            String rawScene,
            String cursor,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        ListRemindersQuery query = ListRemindersQuery.builder()
                .scene(scene)
                .cursor(cursor)
                .build();
        return commentManager.listInteractionReminders(query);
    }

    /**
     * 9. 查询当前用户在指定场景下的未读互动提醒数。
     */
    public CommentApiResponse<CommentUnreadCountDTO> getUnreadReminderCount(String rawScene, UserContext user) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        return commentManager.getUnreadReminderCount(scene);
    }

    /**
     * 10. 批量标记指定互动提醒为已读。
     */
    public CommentApiResponse<CommentReadResultDTO> markRemindersRead(
            String rawScene,
            MarkRemindersReadReqDTO req,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        if (req == null) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
        return commentManager.markRemindersRead(scene, dtoConverter.toMarkRemindersReadRequest(req));
    }

    /**
     * 11. 将当前用户的全部互动提醒标记为已读。
     */
    public CommentApiResponse<CommentReadAllResultDTO> markAllRemindersRead(
            String rawScene,
            ReadAllRemindersReqDTO req,
            UserContext user
    ) {
        requireActor(user);
        String scene = resolveScene(rawScene);
        return commentManager.markAllRemindersRead(scene, new EmptyCommentRequest());
    }

    private static void requireActor(UserContext user) {
        if (user == null || !user.isAuthenticated() || user.getUserId() == null || user.getUserId() <= 0L) {
            throw CommentGatewayException.ofReason("permission_denied");
        }
    }

    private static Long requirePositiveCanonicalId(String raw) {
        if (raw == null || !POSITIVE_CANONICAL_DIGITS.matcher(raw).matches()) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
        try {
            long value = Long.parseLong(raw);
            if (value <= 0L) {
                throw CommentGatewayException.ofReason("invalid_argument");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
    }

    private static Integer parseOptionalPositiveInt(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        if (!POSITIVE_CANONICAL_DIGITS.matcher(raw).matches()) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
        try {
            int value = Integer.parseInt(raw);
            if (value <= 0) {
                throw CommentGatewayException.ofReason("invalid_argument");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
    }
}
