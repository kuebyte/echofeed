package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理后台单条评论详情请求 DTO（主发现流与精选频道共用）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class AdminCommentDetailReqDTO extends StrictCommentReqDTO {

    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long commentId;
}
