package com.echofeed.api.post.dto.rank;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 贡献积分规则单项 DTO（如 POST / COMMENT 对应的基础分与精选加分）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ScoreRuleItemDTO {

    /**
     * 内容类型标识（POST / COMMENT）
     */
    @JsonProperty("content_type")
    private String contentType;

    /**
     * 基础贡献分值
     */
    @JsonProperty("base_points")
    private int basePoints;

    /**
     * 入选精选额外加分
     */
    @JsonProperty("featured_points")
    private int featuredPoints;
}
