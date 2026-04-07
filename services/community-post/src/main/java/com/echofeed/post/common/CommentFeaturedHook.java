package com.echofeed.post.common;

import java.time.OffsetDateTime;

/**
 * 贡献积分引擎与评论域之间的解耦钩子（查询评论摘要及通知评论精选状态变更）。
 */
public interface CommentFeaturedHook {

    /**
     * 查询评论内容摘要（不存在返回 null）。
     */
    PostFeaturedHook.ContentSummary findCommentSummary(long commentId);

    /**
     * 评论精选状态变更后通知评论域同步状态（如记录精选标记或失效缓存）。
     */
    void onCommentFeaturedChanged(long commentId, boolean featured, OffsetDateTime featuredAt);
}
