package com.echofeed.post.dto.templategroup;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 管理端校验模板组名称是否重复请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CheckTemplateGroupNameReqDTO {

    private String name;

    @JsonProperty("exclude_id")
    @JsonAlias({"excludeId"})
    @JsonStringId
    private Long excludeId;
}
