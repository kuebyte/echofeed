package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理后台单条评论操作日志分页请求 DTO（主发现流与精选频道共用）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class AdminCommentOperationsReqDTO extends StrictCommentReqDTO {

    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long commentId;

    @Min(value = 1, message = "page 必须大于等于 1")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveInt.class)
    private Integer page = 1;

    @Min(value = 1, message = "pageSize 必须大于等于 1")
    @Max(value = 100, message = "pageSize 不能超过 100")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveInt.class)
    private Integer pageSize = CommentConstants.DEFAULT_ADMIN_PAGE_SIZE;

    public int pageOrDefault() {
        return page != null ? page : 1;
    }

    public int pageSizeOrDefault() {
        return pageSize != null ? pageSize : CommentConstants.DEFAULT_ADMIN_PAGE_SIZE;
    }
}
