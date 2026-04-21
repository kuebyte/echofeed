package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 精选频道一次性发评机会状态 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentOpportunityVO {

    private boolean available;

    @JsonStringId
    private long myCommentId;
}
