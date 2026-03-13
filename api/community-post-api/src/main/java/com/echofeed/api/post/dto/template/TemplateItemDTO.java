package com.echofeed.api.post.dto.template;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发帖封面模板项 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TemplateItemDTO {

    /**
     * 模板项主键 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 模板图片地址
     */
    @JsonProperty("image_url")
    private String imageUrl;

    /**
     * 排序序号
     */
    @JsonProperty("sort_order")
    private long sortOrder;
}
