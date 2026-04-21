package com.echofeed.post.comment.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 评论双向游标分页视图 VO。
 */
@Data
public non-sealed class CommentPageVO implements CommentListPayloadVO {

    private String scene = "";

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private CommentPageSummaryVO summary;

    private String rankingContext = "";

    private List<CommentViewVO> items = new ArrayList<>();

    private boolean hasBefore;

    private String beforeCursor;

    private boolean hasAfter;

    private String afterCursor;
}
