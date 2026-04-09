package com.echofeed.post.dto.tag;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 标签树查询请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TagTreeReqDTO {

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    private Integer targetAudience;
}
