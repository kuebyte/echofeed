package com.echofeed.post.comment.vo;

/**
 * 批量标记互动提醒已读响应 VO。
 */
public record CommentReadVO(String scene, long changedCount, long unreadCount) {
}
