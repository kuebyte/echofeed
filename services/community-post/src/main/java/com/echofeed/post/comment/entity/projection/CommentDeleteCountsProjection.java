package com.echofeed.post.comment.entity.projection;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 主发现流递归 CTE 级联软删统计校验投影。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentDeleteCountsProjection {

    private long removed;
    private long extRemoved;
    private long parentsExpected;
    private long parentsUpdated;
    private long statesUpdated;
}
