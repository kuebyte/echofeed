package com.echofeed.api.post.dto.template;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 可用发帖模板组列表响应体（对应 {@code POST /api/v1/template-groups/available} 与 {@code GET /api/v1/template-groups}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TemplateGroupListResponse {

    /**
     * 可用模板组列表
     */
    @JsonProperty("list")
    private List<TemplateGroupDTO> list;
}
