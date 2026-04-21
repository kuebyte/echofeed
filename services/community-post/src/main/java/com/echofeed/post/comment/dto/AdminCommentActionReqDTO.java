package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理后台评论治理动作请求 DTO（discover 支持 pin/unpin，featured 支持 select/notSelect/unselect/riskDelete/restore）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class AdminCommentActionReqDTO extends StrictCommentReqDTO {

    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long commentId;

    @NotNull(message = "action 不能为空")
    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String action;

    @NotNull(message = "clientRequestId 不能为空")
    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String clientRequestId;

    @PositiveOrZero(message = "expectedPinnedCommentId 不能为负数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.NonNegativeLong.class)
    private Long expectedPinnedCommentId;

    @PositiveOrZero(message = "expectedVersion 不能为负数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.NonNegativeLong.class)
    private Long expectedVersion;

    public long expectedPinnedCommentIdOrZero() {
        return expectedPinnedCommentId != null ? expectedPinnedCommentId : 0L;
    }

    public long expectedVersionOrZero() {
        return expectedVersion != null ? expectedVersion : 0L;
    }
}
