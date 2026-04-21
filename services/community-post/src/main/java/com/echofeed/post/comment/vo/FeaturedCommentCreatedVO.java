package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

/**
 * 精选频道发评成功响应 VO（严格保持精简契约，不输出 {@code isAnonymous}/{@code anonymousNo}/{@code comment}）。
 */
@Data
public final class FeaturedCommentCreatedVO implements CommentCreatedVO {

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
