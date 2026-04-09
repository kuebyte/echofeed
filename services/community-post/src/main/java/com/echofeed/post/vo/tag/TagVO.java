package com.echofeed.post.vo.tag;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 标签基础视图对象（供帖子详情/摘要/看板嵌套展示）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TagVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("name")
    private String name;

    @JsonProperty("category_id")
    @JsonStringId
    private Long categoryId;
}
