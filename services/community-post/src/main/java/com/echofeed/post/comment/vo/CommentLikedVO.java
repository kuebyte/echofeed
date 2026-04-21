package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 点赞/取消点赞响应 VO（纯对外契约对象，不夹带任何内部通知字段）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentLikedVO {

    private String scene = "";

    @JsonStringId
    private long commentId;

    private boolean likedByMe;

    private long likeCount;

    private boolean rankingRefreshRequired;
}
