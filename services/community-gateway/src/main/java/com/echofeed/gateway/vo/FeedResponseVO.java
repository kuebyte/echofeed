package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Feed 推荐接口响应载荷视图（对应 {@code GET /api/v1/community/feed}）。
 */
public record FeedResponseVO(
        @JsonProperty("list") List<?> list,
        @JsonProperty("has_more") boolean hasMore,
        @JsonProperty("session_id") String sessionId,
        @JsonProperty("debug_info") @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ScoreDebugItemVO> debugInfo
) {
}
