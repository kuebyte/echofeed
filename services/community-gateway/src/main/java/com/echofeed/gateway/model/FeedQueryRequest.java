package com.echofeed.gateway.model;

/**
 * Feed 推荐管线内部查询参数模型。
 */
public record FeedQueryRequest(
        String scene,
        String sessionId,
        int pageIndex,
        int pageSize,
        int communityType,
        boolean debug
) {
}
