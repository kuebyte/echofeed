package com.echofeed.post.comment.vo;

/**
 * 发评成功或幂等重放响应联合类型（主发现流返回 {@link DiscoverCommentCreatedVO}，
 * 精选频道返回精简契约 {@link FeaturedCommentCreatedVO}，彻底消除手写 {@code JsonSerializer}）。
 */
public sealed interface CommentCreatedVO permits DiscoverCommentCreatedVO, FeaturedCommentCreatedVO {

    long getCommentId();

    String getStatus();

    String getScene();
}
