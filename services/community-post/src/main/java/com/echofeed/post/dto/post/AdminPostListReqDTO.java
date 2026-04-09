package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 管理端帖子分页检索请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class AdminPostListReqDTO {

    private String scene;

    private int page = 1;

    @JsonProperty("page_size")
    @JsonAlias({"pageSize"})
    private int pageSize = 20;

    private String keyword;

    private Integer status;

    @JsonProperty("content_source")
    @JsonAlias({"contentSource"})
    private Integer contentSource;

    @JsonProperty("post_type")
    @JsonAlias({"postType"})
    private Integer postType;

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    private List<Integer> targetAudience;

    @JsonProperty("comments_enabled")
    @JsonAlias({"commentsEnabled"})
    private Boolean commentsEnabled;

    @JsonProperty("tag_id")
    @JsonAlias({"tagId"})
    @JsonStringId
    private Long tagId;

    @JsonProperty("is_pinned")
    @JsonAlias({"isPinned"})
    private Boolean isPinned;

    @JsonProperty("is_featured")
    @JsonAlias({"isFeatured"})
    private Boolean isFeatured;

    @JsonProperty("start_time")
    @JsonAlias({"startTime"})
    private String startTime;

    @JsonProperty("end_time")
    @JsonAlias({"endTime"})
    private String endTime;
}
