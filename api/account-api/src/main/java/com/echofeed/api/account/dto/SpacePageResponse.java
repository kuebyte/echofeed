package com.echofeed.api.account.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 空间分页目录响应体（对应 {@code GET /api/v1/spaces}，供积分对账与运营后台分页拉取全量空间）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpacePageResponse {

    /**
     * 当前页空间条目列表
     */
    @JsonProperty("items")
    private List<SpaceInfoDTO> items;

    /**
     * 满足条件的空间总条数
     */
    @JsonProperty("total")
    private long total;

    /**
     * 当前页码（从 1 开始）
     */
    @JsonProperty("page")
    private int page;

    /**
     * 每页大小
     */
    @JsonProperty("page_size")
    private int pageSize;
}
