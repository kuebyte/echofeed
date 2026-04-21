package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

/**
 * 单篇帖子评论摘要项 VO。
 */
@Data
public class CommentSummaryItemVO {

    @JsonStringId
    private long postId;

    private String status = "";

    private long publicCommentCount;

    private long publicRootCount;

    private boolean submitEnabled;

    private boolean commentsEnabled;

    private long publicCount;

    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private long visibleCount;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private CommentOpportunityVO opportunity;
}
