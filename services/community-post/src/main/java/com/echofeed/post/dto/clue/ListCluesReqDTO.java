package com.echofeed.post.dto.clue;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 管理端投稿线索分页列表请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ListCluesReqDTO {

    private int page = 1;

    @JsonProperty("page_size")
    @JsonAlias({"pageSize"})
    private int pageSize = 20;

    private Integer status;

    @JsonProperty("start_time")
    @JsonAlias({"startTime"})
    private String startTime;

    @JsonProperty("end_time")
    @JsonAlias({"endTime"})
    private String endTime;

    @JsonProperty("author_name")
    @JsonAlias({"authorName"})
    private String authorName;

    @JsonProperty("space_name")
    @JsonAlias({"spaceName"})
    private String spaceName;

    private String description;

    @JsonProperty("content_direction")
    @JsonAlias({"contentDirection"})
    @JsonStringIdList
    private List<Long> contentDirection;
}
