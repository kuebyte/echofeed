package com.echofeed.post.vo.common;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 健康检查探针响应视图对象（{@code GET /healthz}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class HealthStatusVO {

    @JsonProperty("status")
    private String status;

    @JsonProperty("response_time")
    private long responseTime;
}
