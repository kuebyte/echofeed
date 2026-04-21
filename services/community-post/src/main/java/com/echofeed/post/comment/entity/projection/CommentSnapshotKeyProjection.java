package com.echofeed.post.comment.entity.projection;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 评论排序快照关键锚点投影（cutoffId 与置顶根评论 ID）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentSnapshotKeyProjection {

    private long cutoffId;
    private long pinRootId;
}
