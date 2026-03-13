package com.echofeed.api.post.dto.common;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 通用布尔成功操作响应体（对应 {@code {"success": true}} 契约）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class SuccessResponse {

    /**
     * 操作是否成功
     */
    @JsonProperty("success")
    private boolean success;
}
