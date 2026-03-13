package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 倒排索引召回查询响应体（对应 {@code GET /internal/v1/community/inverted-index}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvertedIndexResponse {

    /**
     * 按分值倒序召回的帖子 ID 列表
     */
    @JsonProperty("post_ids")
    @JsonStringIdList
    private List<Long> postIds;

    /**
     * 当前倒排索引中的候选帖子总数
     */
    @JsonProperty("total")
    private long total;
}
