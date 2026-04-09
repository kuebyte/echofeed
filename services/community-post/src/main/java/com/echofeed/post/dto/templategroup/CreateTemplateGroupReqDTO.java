package com.echofeed.post.dto.templategroup;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.echofeed.post.common.TemplateAudienceDeserializer;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.Valid;
import lombok.Data;

import java.util.List;

/**
 * 管理端创建模板组请求 DTO（强类型 {@code Integer targetAudience}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateTemplateGroupReqDTO {

    private String name;

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    @JsonDeserialize(using = TemplateAudienceDeserializer.class)
    private Integer targetAudience;

    @Valid
    private List<TemplateItemReqDTO> items;

    @JsonProperty("operator_id")
    @JsonAlias({"operatorId"})
    @JsonStringId
    private Long operatorId;
}
