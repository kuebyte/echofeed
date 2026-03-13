package com.echofeed.api.pool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户当日场景浏览时长校验结果（对应 {@code GET /internal/v1/community/browse-duration/validate}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BrowseDurationResultDTO {

    /**
     * 当前是否允许继续浏览该频道
     */
    @JsonProperty("allowed")
    private boolean allowed;

    /**
     * 当日剩余可浏览时长（秒）
     */
    @JsonProperty("remaining_seconds")
    private long remainingSeconds;

    /**
     * 当日已累计浏览时长（秒）
     */
    @JsonProperty("accumulated_seconds")
    private long accumulatedSeconds;
}
