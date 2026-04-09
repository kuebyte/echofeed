package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 管理端数据看板查询请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostDashboardReqDTO {

    private int page = 1;

    @JsonProperty("page_size")
    @JsonAlias({"pageSize"})
    private int pageSize = 20;

    private String keyword;

    @JsonProperty("tag_id")
    @JsonAlias({"tagId"})
    @JsonStringId
    private Long tagId;

    @JsonProperty("tag_category_id")
    @JsonAlias({"tagCategoryId"})
    @JsonStringId
    private Long tagCategoryId;

    @JsonProperty("target_audience")
    @JsonAlias({"targetAudience"})
    private Integer targetAudience;

    @JsonProperty("content_source")
    @JsonAlias({"contentSource"})
    private Integer contentSource;

    @JsonProperty("sort_by")
    @JsonAlias({"sortBy"})
    private String sortBy;

    @JsonProperty("sort_order")
    @JsonAlias({"sortOrder"})
    private String sortOrder;
}
