package com.echofeed.collector.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 服务存活探针响应 VO（序列化为 {@code {"status":"ok"}}）。
 *
 * @param status 探针状态标识
 */
public record HealthStatusVO(
        @JsonProperty("status") String status
) {
    /**
     * 正常存活状态单例
     */
    public static final HealthStatusVO OK = new HealthStatusVO("ok");
}
