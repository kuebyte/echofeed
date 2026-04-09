package com.echofeed.post.dto.templategroup;

import com.echofeed.post.common.TemplateAudienceDeserializer;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

/**
 * 管理端分页查询模板组请求 DTO（强类型 {@code Integer targetAudience}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ListTemplateGroupReqDTO {

    private String name;

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    @JsonDeserialize(using = TemplateAudienceDeserializer.class)
    private Integer targetAudience;

    private Long status;

    @JsonProperty("created_at_start")
    @JsonAlias({"createTimeStart"})
    private Long createdAtStart;

    @JsonProperty("created_at_end")
    @JsonAlias({"createTimeEnd"})
    private Long createdAtEnd;

    @JsonProperty("page_num")
    @JsonAlias({"pageNo", "page"})
    private int pageNum = 1;

    @JsonProperty("page_size")
    @JsonAlias({"pageSize"})
    private int pageSize = 20;
}
