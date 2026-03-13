package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Feed 多因子排序得分拆解明细。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ScoreComponentsDTO {

    /**
     * 帖子主键 ID
     */
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    /**
     * 基础分
     */
    @JsonProperty("base")
    private int base;

    /**
     * 置顶加成分
     */
    @JsonProperty("pin_bonus")
    private int pinBonus;

    /**
     * 时效加成分
     */
    @JsonProperty("recent_bonus")
    private int recentBonus;

    /**
     * 曝光未点击降权分
     */
    @JsonProperty("no_click_penalty")
    private int noClickPenalty;

    /**
     * 已读沉底降权分
     */
    @JsonProperty("read_penalty")
    private int readPenalty;

    /**
     * 优质内容回捞得分
     */
    @JsonProperty("quality_recall")
    private double qualityRecall;

    /**
     * 综合最终得分
     */
    @JsonProperty("final")
    private double finalScore;
}
