package com.echofeed.post.comment.entity.projection;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子状态与受众可见性校验投影（用于只读校验、{@code FOR SHARE} 与 {@code FOR UPDATE} 锁行）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentPostCheckProjection {

    private long id;
    private int status;
    private boolean deleted;
    private boolean visible;
    private boolean commentsEnabled;
}
