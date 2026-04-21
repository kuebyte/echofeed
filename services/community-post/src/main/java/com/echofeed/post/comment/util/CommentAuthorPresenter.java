package com.echofeed.post.comment.util;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.entity.CommentEntity;
import com.echofeed.post.comment.vo.AnonymousReminderActorVO;
import com.echofeed.post.comment.vo.AnonymousReplyToVO;
import com.echofeed.post.comment.vo.CommentAuthorVO;
import com.echofeed.post.comment.vo.CommentReminderActorVO;
import com.echofeed.post.comment.vo.CommentReplyToVO;
import com.echofeed.post.comment.vo.DiscoverAnonymousAuthorVO;
import com.echofeed.post.comment.vo.DiscoverRealAuthorVO;
import com.echofeed.post.comment.vo.FeaturedAuthorVO;
import com.echofeed.post.comment.vo.RealReminderActorVO;
import com.echofeed.post.comment.vo.RealReplyToVO;

/**
 * 评论作者、被回复目标与互动提醒行为者安全投影器（严格落实匿名白名单与 discover/featured 差异化契约）。
 */
public final class CommentAuthorPresenter {

    private CommentAuthorPresenter() {
    }

    /**
     * 构造主发现流实名作者展示 VO。
     */
    public static DiscoverRealAuthorVO presentRealAuthor(
            long userId,
            String name,
            long spaceId,
            String spaceName,
            boolean self
    ) {
        String safeName = name != null ? name : "";
        String safeSpaceName = spaceName != null ? spaceName : "";
        return DiscoverRealAuthorVO.builder()
                .self(self)
                .avatar("")
                .userId(userId)
                .displayName(safeName)
                .avatarText(CommentContentRules.avatarTextFromName(safeName))
                .spaceId(spaceId)
                .spaceName(safeSpaceName)
                .avatarUrl("")
                .build();
    }

    /**
     * 按评论持久化实体与查看者 ID 构造主发现流公开作者展示 VO：
     * 匿名态强制返回 3 字段白名单 {@link DiscoverAnonymousAuthorVO}，缺失匿名编号直接抛错严禁回退实名。
     */
    public static CommentAuthorVO presentDiscoverCommentAuthor(CommentEntity comment, long viewerId) {
        long authorId = comment.getAuthorId() != null ? comment.getAuthorId() : 0L;
        boolean self = authorId == viewerId;
        if (Boolean.TRUE.equals(comment.getAnonymous())) {
            return DiscoverAnonymousAuthorVO.of(comment.getAnonymousNo(), self);
        }
        long spaceId = comment.getAuthorSpaceId() != null ? comment.getAuthorSpaceId() : 0L;
        return presentRealAuthor(authorId, comment.getAuthorName(), spaceId, comment.getAuthorSpaceName(), self);
    }

    /**
     * 按评论持久化实体与查看者 ID 构造精选频道作者展示 VO（省略 {@code isSelf}）。
     */
    public static FeaturedAuthorVO presentFeaturedCommentAuthor(CommentEntity comment, long viewerId) {
        long authorId = comment.getAuthorId() != null ? comment.getAuthorId() : 0L;
        boolean isMine = authorId == viewerId;
        int status = comment.getStatus() != null ? comment.getStatus() : 0;
        if (Boolean.TRUE.equals(comment.getAnonymous())) {
            return FeaturedAuthorVO.builder()
                    .displayName(comment.getAnonymousNickname() != null ? comment.getAnonymousNickname() : "")
                    .avatarUrl(comment.getAnonymousAvatarKey() != null ? comment.getAnonymousAvatarKey() : "")
                    .build();
        }
        if (isMine || status == CommentConstants.STATUS_PUBLISHED) {
            return FeaturedAuthorVO.builder()
                    .userId(authorId)
                    .displayName(comment.getAuthorName() != null ? comment.getAuthorName() : "")
                    .avatarUrl(comment.getAuthorAvatarUrl() != null ? comment.getAuthorAvatarUrl() : "")
                    .build();
        }
        return FeaturedAuthorVO.builder().build();
    }

    /**
     * 构造被回复对象安全投影：公开匿名目标严格返回 {@link AnonymousReplyToVO}（无 {@code userId}），管理端保留实名资料。
     */
    public static CommentReplyToVO presentReplyTo(
            long parentCommentId,
            long parentAuthorId,
            String parentAuthorName,
            boolean parentAnonymous,
            Long parentAnonymousNo,
            long viewerId,
            boolean admin
    ) {
        boolean self = parentAuthorId == viewerId;
        if (parentAnonymous && !admin) {
            return AnonymousReplyToVO.of(parentCommentId, parentAnonymousNo, self);
        }
        return RealReplyToVO.builder()
                .self(self)
                .avatar("")
                .commentId(parentCommentId)
                .userId(parentAuthorId)
                .displayName(parentAuthorName != null ? parentAuthorName : "")
                .build();
    }

    /**
     * 构造站内互动提醒行为者安全投影（匿名不回退实名）。
     */
    public static CommentReminderActorVO presentReminderActor(
            boolean anonymous,
            Long anonymousNo,
            String displayName,
            String avatarText
    ) {
        if (anonymous) {
            String anonName = (anonymousNo != null && anonymousNo > 0L)
                    ? CommentConstants.ANONYMOUS_NAME_PREFIX + anonymousNo
                    : "";
            return AnonymousReminderActorVO.of(anonymousNo, anonName);
        }
        return RealReminderActorVO.builder()
                .avatar("")
                .displayName(displayName != null ? displayName : "")
                .avatarText(avatarText != null ? avatarText : "")
                .build();
    }
}
