package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 评论前端展示视图 VO（兼容 discover 与 featured 全场景，64-bit ID 统一通过 {@link JsonStringId} 输出）。
 */
@Data
public class CommentViewVO {

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String anonymousNo = "";

    @JsonStringId
    private long id;

    @JsonStringId
    private long postId;

    @JsonStringId
    private long parentId;

    @JsonStringId
    private long rootId;

    private int level;

    private String scene = "";

    private CommentAuthorVO author;

    private String content = "";

    private long createdAt;

    private long publishedAt;

    private long likeCount;

    private boolean likedByMe;

    private long directReplyCount;

    private long replyCount;

    @JsonProperty("isPinned")
    private boolean pinned;

    @JsonProperty("isHot")
    private boolean hot;

    @JsonProperty("isFeatured")
    private boolean featured;

    private boolean canDelete;

    private boolean canReply;

    private boolean canPin;

    private CommentReplyToVO replyTo;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private CommentPageVO repliesPreview;

    @JsonProperty("isMine")
    private boolean mine;

    @JsonProperty("isAnonymous")
    private boolean anonymous;

    private String status = "";

    private String visibility = "";

    private boolean canLike;
}
