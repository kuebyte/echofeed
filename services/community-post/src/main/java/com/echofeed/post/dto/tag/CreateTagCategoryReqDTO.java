package com.echofeed.post.dto.tag;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 创建标签分类请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateTagCategoryReqDTO {

    private String name;

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    private int targetAudience;

    @JsonProperty("sort_order")
    @JsonAlias({"sortOrder"})
    private int sortOrder;
}
