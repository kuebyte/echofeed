package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 月度积分快照批次运行结果响应 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BatchRunVO {

    @JsonProperty("batch_id")
    @JsonStringId
    private Long batchId;

    @JsonProperty("cutoff_at")
    private String cutoffAt;

    @JsonProperty("skipped")
    private boolean skipped;

    @JsonProperty("months")
    private int months;
}
