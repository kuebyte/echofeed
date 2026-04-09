package com.echofeed.post.vo.templategroup;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 模板组名称查重响应视图对象（{@code POST /api/admin/v1/template-groups/check-name}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TemplateGroupNameCheckVO {

    @JsonProperty("exists")
    private boolean exists;

    @JsonProperty("available")
    private boolean available;
}
