package com.echofeed.post.dto.templategroup;

import com.echofeed.post.common.TemplateAudienceDeserializer;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

/**
 * C 端查询可用模板组请求 DTO（强类型 {@code Integer targetAudience}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class AvailableTemplateGroupReqDTO {

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    @JsonDeserialize(using = TemplateAudienceDeserializer.class)
    private Integer targetAudience;
}
