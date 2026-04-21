package com.echofeed.post.comment.entity.projection;

import com.echofeed.post.comment.entity.CommentEntity;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理端评论列表与详情联查投影（含帖子标题、点赞数、置顶/热门 ID、帖子可操作状态、最近操作人及累计积分）。
 */
@Data
public class AdminCommentProjection {

    private CommentEntity comment = new CommentEntity();
    private String postTitle = "";
    private long likeCount;
    private long pinnedId;
    private long hotId;
    private boolean postOperable;
    private String latestOperatorName = "";
    private LocalDateTime latestOperatedAt;
    private int totalPoints;
}
