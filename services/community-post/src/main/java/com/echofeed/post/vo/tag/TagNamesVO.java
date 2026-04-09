package com.echofeed.post.vo.tag;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 标签 ID 到名称映射响应视图对象（{@code GET /api/v1/tags/names}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TagNamesVO {

    @JsonProperty("names")
    private Map<String, String> names;
}
