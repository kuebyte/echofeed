package com.echofeed.api.pool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 用户-帖子累计曝光次数批量查询响应体（对应 {@code POST /internal/v1/community/post/exposure}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ExposureQueryResponse {

    /**
     * 各帖子的累计曝光计数列表
     */
    @JsonProperty("items")
    private List<ExposureItemDTO> items;
}
