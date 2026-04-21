package com.echofeed.post.comment.entity.projection;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 互动提醒联查投影（附带目标帖子/评论状态与内容摘要）。
 */
@Data
public class InteractionReminderProjection {

    private long id;
    private String scene = "";
    private String type = "";
    private long recipientId;
    private long actorId;
    private long postId;
    private long sourceCommentId;
    private long parentCommentId;
    private long rootCommentId;
    private String actorName = "";
    private boolean actorAnonymous;
    private Long actorAnonymousNo;
    private Long readAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private int deleted;
    private String targetStatus = "";
    private String targetExcerpt = "";
    private String parentExcerpt = "";
}
