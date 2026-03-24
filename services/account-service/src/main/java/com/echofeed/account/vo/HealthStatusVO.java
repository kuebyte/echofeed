package com.echofeed.account.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 服务健康存活探针响应视图对象（GET /healthz）。
 */
public record HealthStatusVO(
        @JsonProperty("status") String status
) {

    /**
     * 健康正常响应单例
     */
    public static final HealthStatusVO OK = new HealthStatusVO("ok");
}
