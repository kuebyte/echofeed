package com.echofeed.post.score.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一次内容积分操作内单个来源的分值变动明细 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ScoreSourceDeltaVO {

    @JsonProperty("source")
    private String source;

    @JsonProperty("delta")
    private int delta;
}
