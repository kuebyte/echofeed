package com.echofeed.api.post.dto.tag;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 标签分类树查询响应体（对应 {@code POST /api/v1/posts/tags-tree} 与 {@code GET /api/v1/tags/tree}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TagTreeResponse {

    /**
     * 标签分类树列表
     */
    @JsonProperty("list")
    private List<TagTreeNodeDTO> list;
}
