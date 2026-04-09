package com.echofeed.post.dto.feed;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 管理端触发 Feed 倒排全量重建请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class RebuildFeedReqDTO {

    @NotBlank(message = "scene 不能为空")
    @JsonProperty("scene")
    private String scene;
}
