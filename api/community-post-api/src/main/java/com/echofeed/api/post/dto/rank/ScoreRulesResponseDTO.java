package com.echofeed.api.post.dto.rank;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 贡献积分规则与可选月份列表公开响应 DTO（对应 {@code GET /api/v1/community/contribution-rank/rules}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ScoreRulesResponseDTO {

    /**
     * 积分规则明细列表
     */
    @JsonProperty("items")
    @Builder.Default
    private List<ScoreRuleItemDTO> items = new ArrayList<>();

    /**
     * 可选统计月份列表（YYYY-MM）
     */
    @JsonProperty("months")
    @Builder.Default
    private List<String> months = new ArrayList<>();
}
