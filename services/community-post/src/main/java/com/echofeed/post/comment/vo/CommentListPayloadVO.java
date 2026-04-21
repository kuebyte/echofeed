package com.echofeed.post.comment.vo;

/**
 * 评论列表接口返回载荷联合类型（主发现流返回 {@link CommentPageVO}，精选频道返回 {@link FeaturedCommentListVO}）。
 */
public sealed interface CommentListPayloadVO permits CommentPageVO, FeaturedCommentListVO {
}
