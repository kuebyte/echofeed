package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端内容积分操作记录项 VO（同一事件且同一操作秒的多来源变动已合并）。
 */
@Data
public class ScoreOperationVO {

    @JsonProperty("operation")
    private String operation;

    @JsonProperty("operated_at")
    private long operatedAt;

    @JsonProperty("delta")
    private int delta;

    @JsonProperty("sources")
    private List<ScoreSourceDeltaVO> sources = new ArrayList<>();

    @JsonProperty("creator_id")
    @JsonStringId
    private Long creatorId;

    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    @JsonProperty("attributed_month")
    private String attributedMonth;

    @JsonProperty("origin_occurred_at")
    private long originOccurredAt;
}
