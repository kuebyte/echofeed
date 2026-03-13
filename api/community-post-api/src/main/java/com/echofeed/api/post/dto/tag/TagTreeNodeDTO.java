package com.echofeed.api.post.dto.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 标签分类树一级分类节点 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TagTreeNodeDTO {

    /**
     * 标签分类主键 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 分类名称
     */
    @JsonProperty("name")
    private String name;

    /**
     * 投放频道编码
     */
    @JsonProperty("target_audience")
    private int targetAudience;

    /**
     * 排序权重
     */
    @JsonProperty("sort_order")
    private int sortOrder;

    /**
     * 该分类下的子标签列表
     */
    @JsonProperty("children")
    private List<TagChildDTO> children;
}
