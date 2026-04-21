package com.echofeed.post.comment.util;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * HMAC 签名游标载荷（外部 HMAC 载荷字段名严格冻结，严禁重命名）：
 * 携带冻结的排序上下文、端点标识、根评论 ID、翻页方向、排序版本及锚点键。
 */
public record CommentCursorPayload(
        CommentRanking ranking,
        String endpoint,
        long rootId,
        String direction,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) String order,
        CommentSortKey anchor
) {
}
