package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 网关存活探针响应视图（对应 {@code GET /healthz}）。
 */
public record HealthStatusVO(
        @JsonProperty("status") int status,
        @JsonProperty("code") int code,
        @JsonProperty("message") String message
) {
    public static HealthStatusVO ok() {
        return new HealthStatusVO(200, 0, "ok");
    }
}
