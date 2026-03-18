package com.echofeed.collector.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Collections;
import java.util.List;

/**
 * 分钟级频控榜单查询响应数据 VO。
 *
 * @param minute 实际命中的北京时间自然分钟（yyyyMMddHHmm）
 * @param items  按上报次数降序排列的 TopN 榜单，空榜时始终返回空数组 {@code []}
 */
public record FrequencyRankingVO(
        @JsonProperty("minute") String minute,
        @JsonProperty("items") List<FrequencyRankEntryVO> items
) {
    public FrequencyRankingVO {
        items = items != null ? List.copyOf(items) : Collections.emptyList();
    }
}
