package com.echofeed.post.common;

import java.time.OffsetDateTime;

/**
 * 贡献积分引擎通知帖子/评论域精选状态变更及查询内容摘要的解耦钩子。
 */
public interface PostFeaturedHook {

    /**
     * 帖子摘要（供精选/积分对账校验归属空间、创作者与当前可见状态）。
     */
    record ContentSummary(
            long contentId,
            String contentType,
            long authorUserId,
            long spaceId,
            boolean active,
            OffsetDateTime publishedAt
    ) {
    }

    /**
     * 查询帖子内容摘要（不存在返回 null）。
     */
    ContentSummary findPostSummary(long postId);

    /**
     * 帖子精选状态变更后通知帖子域失效详情缓存并同步 Feed 正排 Hash。
     */
    void onPostFeaturedChanged(long postId, boolean featured, OffsetDateTime featuredAt);
}
