package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 管理后台评论列表项 VO。
 */
@Data
public class AdminCommentItemVO {

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String anonymousNo = "";

    @JsonStringId
    private long id;

    @JsonStringId
    private long parentId;

    @JsonStringId
    private long rootId;

    @JsonStringId
    private long userId;

    @JsonStringId
    private long spaceId;

    @JsonStringId
    private long postId;

    private long likeCount;

    private int level;

    private String content = "";

    private String authorName = "";

    private String spaceName = "";

    private String postTitle = "";

    private String status = "";

    @JsonProperty("isPinned")
    private boolean pinned;

    @JsonStringId
    private long pinnedCommentId;

    @JsonProperty("isHot")
    private boolean hot;

    private Instant createdAt;

    private String latestOperatorName = "";

    private Instant latestOperatedAt;

    private long manageVersion;

    private List<String> allowedActions = new ArrayList<>();

    @JsonProperty("isAnonymous")
    private boolean anonymous;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private AdminAuthorVO realAuthor;

    @JsonProperty("isFeatured")
    private boolean featured;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long firstFeaturedAt;

    private int totalPoints;
}
