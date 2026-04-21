package com.echofeed.post.comment.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 评论分页列表头部统计摘要 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentPageSummaryVO {

    private long publicCommentCount;
    private long publicRootCount;
    private boolean submitEnabled;
}
