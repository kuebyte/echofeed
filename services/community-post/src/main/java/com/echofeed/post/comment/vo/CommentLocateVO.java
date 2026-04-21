package com.echofeed.post.comment.vo;

/**
 * 评论精准定位响应联合类型（主发现流返回 {@link DiscoverCommentLocateVO}，精选频道返回 {@link FeaturedCommentLocateVO}，
 * 彻底消除手写 {@code JsonSerializer}）。
 */
public sealed interface CommentLocateVO permits DiscoverCommentLocateVO, FeaturedCommentLocateVO {

    String getTargetStatus();
}
