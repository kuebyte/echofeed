package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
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
 * 正排快照批量查询请求体（适用于发现流与精选流强类型正排批查接口，兼容字符串与数字 ID 入参）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchForwardIndexRequest {

    /**
     * 待查询帖子 ID 列表（非空且单次最多 500 个）
     */
    @NotEmpty(message = "post_ids 不能为空")
    @Size(max = 500, message = "post_ids 单次最多 500 个")
    @JsonProperty("post_ids")
    @JsonStringIdList
    private List<@NotNull(message = "post_id 不能为空") @Positive(message = "post_id 必须为正整数") Long> postIds;

    /**
     * 可选社区类型标识（1=discover，2=featured；强类型路径下可省略）
     */
    @JsonProperty("community_type")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer communityType;

    /**
     * 可选业务场景名（discover / featured）
     */
    @JsonProperty("scene")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String scene;
}
