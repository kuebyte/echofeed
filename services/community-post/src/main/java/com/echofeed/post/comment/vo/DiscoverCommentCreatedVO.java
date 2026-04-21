package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 主发现流发评成功响应 VO（包含匿名标识与完整 {@link CommentViewVO}）。
 */
@Data
public final class DiscoverCommentCreatedVO implements CommentCreatedVO {

    @JsonProperty("isAnonymous")
    private boolean anonymous;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String anonymousNo = "";

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private CommentViewVO comment;

    @JsonStringId
    private long commentId;

    @JsonStringId
    private long postId;

    @JsonStringId
    private long parentId;

    @JsonStringId
    private long rootId;

    private int level;

    private String status = "";

    private long createdAt;

    private long publishedAt;

    private String scene = "";

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private CommentOpportunityVO opportunity;
}
