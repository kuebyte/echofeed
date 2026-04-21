package com.echofeed.post.comment.entity.projection;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 精选频道一次性发评机会与仅本人可见评论联查投影。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentOpportunityProjection {

    private long postId;
    private long commentId;
    private boolean visiblePrivate;
}
