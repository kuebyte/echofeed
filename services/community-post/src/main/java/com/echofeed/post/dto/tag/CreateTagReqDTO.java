package com.echofeed.post.dto.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 创建标签请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateTagReqDTO {

    @JsonProperty("category_id")
    @JsonAlias({"categoryId"})
    @JsonStringId
    private Long categoryId;

    private String name;

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    private int targetAudience;
}
