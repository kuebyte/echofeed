package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 点赞/取消点赞评论请求 DTO（对应 {@code POST /internal/v1/community/comments/like}）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class LikeCommentReqDTO extends StrictCommentReqDTO {

    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long commentId;

    @NotNull(message = "action 不能为空")
    @Pattern(regexp = "^(like|unlike)$", message = "action 仅支持 like 或 unlike")
    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String action;
}
