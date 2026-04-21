package com.echofeed.post.comment.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量帖子评论摘要响应 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentSummaryVO {

    private String scene = "";
    private List<CommentSummaryItemVO> items = new ArrayList<>();
}
