package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子关联标签基础 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TagDTO {

    /**
     * 标签主键 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 标签名称
     */
    @JsonProperty("name")
    private String name;

    /**
     * 所属标签分类 ID
     */
    @JsonProperty("category_id")
    @JsonStringId
    private Long categoryId;
}
