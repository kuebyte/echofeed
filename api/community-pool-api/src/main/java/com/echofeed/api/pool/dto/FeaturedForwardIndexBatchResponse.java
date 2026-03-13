package com.echofeed.api.pool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 精选流正排快照批量查询响应体（对应 {@code POST /internal/v1/community/forward-index/featured/batch}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class FeaturedForwardIndexBatchResponse {

    /**
     * 命中的精选流轻量正排快照列表
     */
    @JsonProperty("items")
    private List<FeaturedForwardIndexItemDTO> items;
}
