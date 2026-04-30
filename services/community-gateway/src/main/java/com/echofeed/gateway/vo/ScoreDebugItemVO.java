package com.echofeed.gateway.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Feed 调试模式单帖打分明细视图（64 位 post_id 统一字符串化）。
 */
public record ScoreDebugItemVO(
        @JsonProperty("post_id") @JsonStringId Long postId,
        @JsonProperty("final") double finalScore,
        @JsonProperty("base") int base,
        @JsonProperty("pin_bonus") int pinBonus,
        @JsonProperty("recent_bonus") int recentBonus,
        @JsonProperty("no_click_penalty") int noClickPenalty,
        @JsonProperty("read_penalty") int readPenalty,
        @JsonProperty("quality_recall") double qualityRecall,
        @JsonProperty("publish_time") long publishTime,
        @JsonProperty("pin_expire_at") long pinExpireAt,
        @JsonProperty("valid_view") int validView,
        @JsonProperty("real_like_count") int realLikeCount,
        @JsonProperty("finish_read_count") int finishReadCount,
        @JsonProperty("exposure_count") int exposureCount,
        @JsonProperty("uv") int uv,
        @JsonProperty("content_source") int contentSource
) {
}
