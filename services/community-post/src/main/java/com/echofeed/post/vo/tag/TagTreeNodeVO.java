package com.echofeed.post.vo.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 标签分类树节点视图对象。
 */
@Data
public class TagTreeNodeVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("name")
    private String name;

    @JsonProperty("target_audience")
    private int targetAudience;

    @JsonProperty("sort_order")
    private int sortOrder;

    @JsonProperty("children")
    private List<TagChildVO> children;
}
