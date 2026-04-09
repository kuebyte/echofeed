package com.echofeed.post.vo.templategroup;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 发帖模板组完整视图对象。
 */
@Data
public class TemplateGroupVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("name")
    private String name;

    @JsonProperty("usage_count")
    private long usageCount;

    @JsonProperty("target_audience")
    private long targetAudience;

    @JsonProperty("status")
    private long status;

    @JsonProperty("created_by")
    @JsonStringId
    private Long createdBy;

    @JsonProperty("updated_by")
    @JsonStringId
    private Long updatedBy;

    @JsonProperty("items")
    private List<TemplateItemVO> items;

    @JsonProperty("created_at")
    private long createdAt;

    @JsonProperty("updated_at")
    private long updatedAt;
}
