package com.echofeed.post.common;

import java.time.OffsetDateTime;

/**
 * 帖子/评论生命周期与贡献积分引擎的解耦钩子（避免模块间循环依赖）。
 */
public interface ScoreReconcileHook {

    /**
     * 帖子发布或定时发布成功后触发积分对账。
     */
    void onPostPublished(long postId, long userId, long spaceId, OffsetDateTime publishedAt);

    /**
     * 帖子下架或软删除后触发积分回滚。
     */
    void onPostRemoved(long postId, OffsetDateTime occurredAt);

    /**
     * 评论发布成功后触发积分对账。
     */
    void onCommentPublished(long commentId, long postId, long userId, long spaceId, OffsetDateTime publishedAt);

    /**
     * 评论删除或屏蔽后触发积分回滚。
     */
    void onCommentRemoved(long commentId, OffsetDateTime occurredAt);
}
