package com.echofeed.post.vo.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 带引用计数的标签管理视图对象。
 */
@Data
public class TagWithCountVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("category_id")
    @JsonStringId
    private Long categoryId;

    @JsonProperty("name")
    private String name;

    @JsonProperty("status")
    private int status;

    @JsonProperty("target_audience")
    private int targetAudience;

    @JsonProperty("use_count")
    private long useCount;

    @JsonProperty("created_at")
    private long createdAt;

    @JsonProperty("updated_at")
    private long updatedAt;
}
