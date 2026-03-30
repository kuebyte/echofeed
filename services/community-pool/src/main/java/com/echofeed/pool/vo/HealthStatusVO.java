package com.echofeed.pool.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 服务健康探针响应 VO（统一收敛 {@code GET /healthz} 至 {@code ApiResponse<HealthStatusVO>}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthStatusVO {

    /**
     * 健康状态（{@code ok}）
     */
    @JsonProperty("status")
    private String status;

    /**
     * 服务名称（{@code community-pool}）
     */
    @JsonProperty("service")
    private String service;
}
