package com.echofeed.api.pool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 内容池数据恢复任务运行状态响应体（对应 {@code GET /internal/v1/community/recovery/status}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class RecoveryStatusResponseDTO {

    /**
     * 当前是否有恢复任务正在执行
     */
    @JsonProperty("running")
    private boolean running;

    /**
     * 最近一次任务开始时间戳（Unix 毫秒）
     */
    @JsonProperty("started_at")
    private Long startedAt;

    /**
     * 最近一次任务结束时间戳（Unix 毫秒）
     */
    @JsonProperty("last_finished_at")
    private Long lastFinishedAt;

    /**
     * 最近一次任务执行结果统计
     */
    @JsonProperty("last_result")
    private RecoveryResultDTO lastResult;
}
