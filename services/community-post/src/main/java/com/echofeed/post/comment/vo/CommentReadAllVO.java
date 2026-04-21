package com.echofeed.post.comment.vo;

/**
 * 全部互动提醒标记已读响应 VO。
 */
public record CommentReadAllVO(String scene, long changedCount, long completedAt) {
}
