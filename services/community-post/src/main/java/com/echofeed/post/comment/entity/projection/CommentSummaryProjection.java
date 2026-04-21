package com.echofeed.post.comment.entity.projection;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 批量帖子评论摘要联查投影。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentSummaryProjection {

    private long postId;
    private int status;
    private boolean deleted;
    private boolean visible;
    private boolean commentsEnabled;
    private long publicCommentCount;
    private long publicRootCount;
}
