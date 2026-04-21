package com.echofeed.post.comment.dto;

import java.time.Duration;

/**
 * 场景级评论运行参数快照。
 */
public record CommentSettingsSnapshot(
        boolean submitEnabled,
        boolean sceneDisabled,
        int rootPageSize,
        int replyPageSize,
        int contentMax,
        Duration cursorTtl,
        int adminMaxPage,
        int adminMaxPageSize,
        int adminMaxKeyword
) {
    public static CommentSettingsSnapshot defaults() {
        return new CommentSettingsSnapshot(true, false, 20, 100, 1000, Duration.ofMinutes(15), 1000, 100, 100);
    }
}
