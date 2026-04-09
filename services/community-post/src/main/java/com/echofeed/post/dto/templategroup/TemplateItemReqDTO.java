package com.echofeed.post.dto.templategroup;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 模板组单条素材项入参 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TemplateItemReqDTO {

    @JsonProperty("image_url")
    @JsonAlias({"imageUrl"})
    private String imageUrl;

    @JsonProperty("sort_order")
    @JsonAlias({"sortOrder"})
    private long sortOrder;
}
