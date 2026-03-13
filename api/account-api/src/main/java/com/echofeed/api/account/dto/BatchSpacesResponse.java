package com.echofeed.api.account.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 内部批量查询空间详情响应体（对应 {@code POST /internal/api/v1/space/batchGetByIds}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchSpacesResponse {

    /**
     * 命中的空间详情列表
     */
    @JsonProperty("spaces")
    private List<SpaceInfoDTO> spaces;
}
