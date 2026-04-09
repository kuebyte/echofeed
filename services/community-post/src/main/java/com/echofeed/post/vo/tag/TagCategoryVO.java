package com.echofeed.post.vo.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 标签分类响应视图对象。
 */
@Data
public class TagCategoryVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("name")
    private String name;

    @JsonProperty("target_audience")
    private int targetAudience;

    @JsonProperty("sort_order")
    private int sortOrder;

    @JsonProperty("created_at")
    private long createdAt;
}
