package com.echofeed.api.pool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 触发 PG -> Redis 索引数据恢复任务请求体（对应 {@code POST /internal/v1/community/recovery/run}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class RecoveryRunRequestDTO {

    /**
     * 是否演练模式（仅统计不写 Redis）
     */
    @JsonProperty("dry_run")
    private boolean dryRun;

    /**
     * 单批扫描处理条数
     */
    @Min(value = 0, message = "batch_size 不能小于 0")
    @JsonProperty("batch_size")
    private int batchSize;

    /**
     * 目标恢复场景（discover / featured / both）
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 是否仅恢复正排索引
     */
    @JsonProperty("forward_only")
    private boolean forwardOnly;

    /**
     * 是否仅恢复倒排索引
     */
    @JsonProperty("inverted_only")
    private boolean invertedOnly;
}
