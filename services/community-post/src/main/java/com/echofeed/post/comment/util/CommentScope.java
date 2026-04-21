package com.echofeed.post.comment.util;

/**
 * 游标与排序快照的信任作用域（外部 HMAC 载荷字段名严格冻结，严禁重命名）：
 * 绑定身份、空间、场景、文章及公开/管理用途。
 */
public record CommentScope(
        long actorId,
        long spaceId,
        String scene,
        long postId,
        String purpose
) {
}
