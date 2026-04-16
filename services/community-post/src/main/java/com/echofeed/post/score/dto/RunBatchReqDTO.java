package com.echofeed.post.score.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 管理端手动触发或重跑月度积分快照批次请求 DTO。
 */
@Data
public class RunBatchReqDTO {

    /**
     * 可选 RFC3339 截止时间（须为过去某个 Asia/Shanghai 12:00）；留空则取最近一次 12:00。
     */
    @Size(max = 64, message = "cutoff_at must be a past 12:00 Asia/Shanghai")
    @JsonProperty("cutoff_at")
    private String cutoffAt;
}
