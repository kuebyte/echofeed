package com.echofeed.api.post.dto.template;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 查询可用发帖模板组请求体（对应 {@code POST /api/v1/template-groups/available}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AvailableTemplateGroupsRequest {

    /**
     * 目标投放对象编码（1=discover，2=featured，可选）
     */
    @Positive(message = "target_audience 必须为正整数")
    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    private Integer targetAudience;
}
