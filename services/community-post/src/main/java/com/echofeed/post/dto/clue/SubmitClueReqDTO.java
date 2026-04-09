package com.echofeed.post.dto.clue;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.echofeed.post.common.StrictBooleanDeserializer;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

import java.util.List;

/**
 * C 端提交投稿线索请求 DTO（严格校验 {@code anonymousEnabled} 原生布尔类型，拒绝显式 {@code null} 或字符串）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class SubmitClueReqDTO {

    @JsonProperty("anonymousEnabled")
    @JsonAlias({"anonymous_enabled"})
    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean anonymousEnabled;

    @JsonProperty("intent_tags")
    @JsonAlias({"intentTags"})
    @JsonStringIdList
    private List<Long> intentTags;

    private String description;

    private List<String> images;

    @JsonProperty("contact_type")
    @JsonAlias({"contactType"})
    private int contactType;

    @JsonProperty("contact_value")
    @JsonAlias({"contactValue"})
    private String contactValue;

    @JsonProperty("content_source")
    @JsonAlias({"contentSource"})
    private int contentSource;

    @JsonProperty("author_name")
    @JsonAlias({"authorName"})
    private String authorName;

    @JsonProperty("space_name")
    @JsonAlias({"spaceName"})
    private String spaceName;

    private String operator;

    @JsonProperty("user_id")
    @JsonAlias({"userId"})
    @JsonStringId
    private Long userId;
}
