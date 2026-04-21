package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 批量查询帖子评论摘要请求 DTO（对应 {@code POST /internal/v1/community/comments/summary}）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class CommentSummaryReqDTO extends StrictCommentReqDTO {

    @NotEmpty(message = "postIds 不能为空")
    @Size(max = CommentConstants.MAX_SUMMARY_POST_IDS, message = "单次最多查询 50 篇帖子摘要")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLongList.class)
    private List<Long> postIds;
}
