package com.echofeed.post.vo.templategroup;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发帖模板素材项视图对象。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TemplateItemVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("image_url")
    private String imageUrl;

    @JsonProperty("sort_order")
    private long sortOrder;
}
