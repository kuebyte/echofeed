package com.echofeed.post.score.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 贡献积分规则与可选月份公开响应 VO（GET /api/v1/community/contribution-rank/rules）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ScoreRulesVO {

    @JsonProperty("items")
    private List<ScoreRuleItemVO> items = new ArrayList<>();

    @JsonProperty("months")
    private List<String> months = new ArrayList<>();
}
