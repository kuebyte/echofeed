package com.echofeed.gateway.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 查询可用发帖模板组 POST 请求体（对应 {@code POST /api/v1/community/template-groups/available}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TemplateGroupQueryDTO {

    /**
     * 可选目标受众编码（1=discover，2=featured；省略时默认 1）
     */
    @Positive(message = "参数错误：target_audience 必须为正整数")
    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    private Integer targetAudience;
}
