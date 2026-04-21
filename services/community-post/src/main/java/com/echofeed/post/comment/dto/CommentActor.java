package com.echofeed.post.comment.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 评论操作主体身份快照（仅由认证与空间归属核验链路构造，绝不信任请求体注入）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommentActor {

    private long id;
    private long spaceId;
    private int role;
    private String name = "";
    private String spaceName = "";
    private String avatarUrl = "";
    private boolean canView;
    private boolean canPin;
    private boolean canManageSetting;

    public CommentActor copy() {
        return new CommentActor(
                id,
                spaceId,
                role,
                name != null ? name : "",
                spaceName != null ? spaceName : "",
                avatarUrl != null ? avatarUrl : "",
                canView,
                canPin,
                canManageSetting
        );
    }
}
