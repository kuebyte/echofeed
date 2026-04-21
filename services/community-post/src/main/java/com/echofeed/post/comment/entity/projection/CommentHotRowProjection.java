package com.echofeed.post.comment.entity.projection;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子当前最热评论标识投影。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentHotRowProjection {

    private long id;
    private long rootId;
}
