package com.echofeed.api.pool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 触发异步数据恢复任务受理响应体（对应 {@code POST /internal/v1/community/recovery/run}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class RecoveryTriggerResponse {

    /**
     * 受理提示消息
     */
    @JsonProperty("message")
    private String message;

    /**
     * 是否演练模式
     */
    @JsonProperty("dry_run")
    private boolean dryRun;
}
