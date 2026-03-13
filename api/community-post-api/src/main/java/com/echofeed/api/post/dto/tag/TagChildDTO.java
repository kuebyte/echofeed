package com.echofeed.api.post.dto.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 标签分类树中的叶子标签节点 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TagChildDTO {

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
     * 目标投放频道编码
     */
    @JsonProperty("target_audience")
    private int targetAudience;
}
