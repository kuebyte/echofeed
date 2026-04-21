package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理端单帖评论游标分页响应 VO（平铺合并分页视图与管理元信息）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CommentAdminPageVO extends CommentPageVO {

    @JsonStringId
    private long postId;

    @JsonStringId
    private Long pinnedCommentId;

    private long publicCommentCount;

    private long publicRootCount;
}
