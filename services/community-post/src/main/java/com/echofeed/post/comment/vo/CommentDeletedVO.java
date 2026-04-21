package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 删除本人评论响应 VO。
 */
@Data
@NoArgsConstructor
public class CommentDeletedVO {

    private String scene = "";

    @JsonStringId
    private long commentId;

    private String status = "deleted";

    private long removedPublicCount;

    public CommentDeletedVO(String scene, long commentId, long removedPublicCount) {
        this.scene = scene != null ? scene : "";
        this.commentId = commentId;
        this.status = "deleted";
        this.removedPublicCount = removedPublicCount;
    }
}
