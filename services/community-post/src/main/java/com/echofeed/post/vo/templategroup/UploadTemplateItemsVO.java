package com.echofeed.post.vo.templategroup;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 上传模板素材项响应视图对象。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UploadTemplateItemsVO {

    @JsonProperty("item_ids")
    @JsonStringIdList
    private List<Long> itemIds;

    @JsonProperty("items")
    private List<TemplateItemVO> items;
}
