package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 社区投稿线索提交回执视图（对应 {@code POST /api/v1/community/clues}）。
 */
public record ClueSubmitVO(
        @JsonProperty("clue_id") String clueId,
        @JsonProperty("submitted_at") long submittedAt,
        @JsonProperty("anonymousEnabled") boolean anonymousEnabled
) {
}
