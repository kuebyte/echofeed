package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子级置顶/取消置顶响应 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentPinnedVO {

    private String scene = "";

    @JsonStringId
    private long postId;

    @JsonStringId
    private Long previousPinnedId;

    @JsonStringId
    private Long pinnedCommentId;
}
