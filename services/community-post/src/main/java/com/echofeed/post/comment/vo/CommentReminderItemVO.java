package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 站内互动提醒单项 VO。
 */
@Data
public class CommentReminderItemVO {

    @JsonStringId
    private long id;

    private String scene = "";

    private String type = "";

    @JsonStringId
    private long postId;

    @JsonStringId
    private long rootCommentId;

    @JsonStringId
    private long parentCommentId;

    @JsonStringId
    private long targetCommentId;

    private CommentReminderActorVO actor;

    private String targetExcerpt = "";

    private String parentExcerpt = "";

    private long createdAt;

    @JsonProperty("isRead")
    private boolean read;

    private String targetStatus = "";
}
