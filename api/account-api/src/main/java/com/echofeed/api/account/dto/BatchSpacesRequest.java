package com.echofeed.api.account.dto;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 内部批量查询空间详情请求体（对应 {@code POST /internal/api/v1/space/batchGetByIds}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchSpacesRequest {

    /**
     * 待查询空间 ID 列表（非空且单次最多 200 个）
     */
    @NotEmpty(message = "space_ids 不能为空")
    @Size(max = 200, message = "space_ids 单次最多 200 个")
    @JsonProperty("space_ids")
    @JsonStringIdList
    private List<@NotNull(message = "space_id 不能为空") @Positive(message = "space_id 必须为正整数") Long> spaceIds;
}
