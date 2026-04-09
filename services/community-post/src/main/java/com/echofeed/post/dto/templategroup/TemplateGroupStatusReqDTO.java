package com.echofeed.post.dto.templategroup;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 管理端更新模板组启停状态请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TemplateGroupStatusReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonStringId
    private Long id;

    private Long status;

    @JsonProperty("operator_id")
    @JsonAlias({"operatorId"})
    @JsonStringId
    private Long operatorId;
}
