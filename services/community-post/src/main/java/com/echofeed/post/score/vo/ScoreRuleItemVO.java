package com.echofeed.post.score.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 积分规则单项 VO（POST / COMMENT）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ScoreRuleItemVO {

    @JsonProperty("content_type")
    private String contentType;

    @JsonProperty("base_points")
    private int basePoints;

    @JsonProperty("featured_points")
    private int featuredPoints;
}
