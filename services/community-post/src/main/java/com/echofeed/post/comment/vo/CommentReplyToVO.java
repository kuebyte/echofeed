package com.echofeed.post.comment.vo;

/**
 * 被回复目标展示视图联合类型（实名返回 {@link RealReplyToVO}，匿名返回严格白名单 {@link AnonymousReplyToVO}）。
 */
public sealed interface CommentReplyToVO permits RealReplyToVO, AnonymousReplyToVO {

    long getCommentId();

    String getDisplayName();
}
