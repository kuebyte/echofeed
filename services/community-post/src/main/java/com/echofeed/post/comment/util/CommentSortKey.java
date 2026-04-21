package com.echofeed.post.comment.util;

/**
 * 评论游标锚点排序键（外部 HMAC 载荷字段名严格冻结，对应 {@code tier + likeCount DESC + publishedAt ASC + id ASC}）。
 */
public record CommentSortKey(
        int tier,
        long likeCount,
        long publishedAt,
        long id
) {
}
