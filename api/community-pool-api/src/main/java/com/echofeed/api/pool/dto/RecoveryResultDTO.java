package com.echofeed.api.pool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 最近一次内容池数据恢复任务执行统计明细。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class RecoveryResultDTO {

    /**
     * 总计扫描处理的帖子数量
     */
    @JsonProperty("total_processed")
    private int totalProcessed;

    /**
     * 写入正排索引条数
     */
    @JsonProperty("forward_written")
    private int forwardWritten;

    /**
     * 写入倒排索引条数
     */
    @JsonProperty("inverted_written")
    private int invertedWritten;

    /**
     * 本次执行是否为演练模式
     */
    @JsonProperty("dry_run")
    private boolean dryRun;

    /**
     * 总耗时（毫秒）
     */
    @JsonProperty("duration_ms")
    private long durationMs;

    /**
     * 失败错误信息（成功时为空串）
     */
    @JsonProperty("error")
    @Builder.Default
    private String error = "";

    /**
     * 演练模式下生成的待执行命令列表（可选）
     */
    @JsonProperty("commands")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private List<String> commands;
}
