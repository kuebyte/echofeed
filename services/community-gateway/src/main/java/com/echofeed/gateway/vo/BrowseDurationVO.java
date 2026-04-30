package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 当日频道累计浏览时长与放行态查询视图（对应 {@code GET /api/v1/community/browse-duration}）。
 */
public record BrowseDurationVO(
        @JsonProperty("scene") String scene,
        @JsonProperty("accumulated_seconds") int accumulatedSeconds,
        @JsonProperty("threshold_seconds") int thresholdSeconds,
        @JsonProperty("allowed") boolean allowed,
        @JsonProperty("last_updated_at") long lastUpdatedAt
) {
}
