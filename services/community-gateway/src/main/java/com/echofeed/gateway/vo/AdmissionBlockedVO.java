package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Value;

/**
 * 频道准入门禁拦截附加提示载荷视图（覆盖白名单、开放时段与每日浏览时长三种门禁提示字段）。
 */
@Value
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AdmissionBlockedVO {

    @JsonProperty("next_open_at")
    String nextOpenAt;

    @JsonProperty("threshold_minutes")
    Integer thresholdMinutes;

    @JsonProperty("major_message")
    String majorMessage;

    @JsonProperty("minor_message")
    String minorMessage;

    @JsonProperty("accumulated_seconds")
    Integer accumulatedSeconds;

    @JsonProperty("threshold_seconds")
    Integer thresholdSeconds;

    @JsonProperty("allowed")
    Boolean allowed;

    @JsonProperty("last_updated_at")
    Long lastUpdatedAt;
}
