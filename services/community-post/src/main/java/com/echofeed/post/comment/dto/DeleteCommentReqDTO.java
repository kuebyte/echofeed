package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 删除本人评论请求 DTO（对应 {@code POST /internal/v1/community/comments/delete}）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class DeleteCommentReqDTO extends StrictCommentReqDTO {

    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long commentId;
}
