package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.enums.CommentErrorCode;
import com.fasterxml.jackson.annotation.JsonAnySetter;

/**
 * 评论请求体严格反序列化基类：拒绝任何未声明的扩展 JSON 属性（如误传 {@code anonymous} 而非 {@code isAnonymous}），
 * 无需独立私建 {@code ObjectMapper} 即可保护冻结协议字段边界。
 */
public abstract class StrictCommentReqDTO {

    @JsonAnySetter
    void rejectUnknownProperty(String name, Object value) {
        throw CommentErrorCode.INVALID_ARGUMENT.toException();
    }
}
