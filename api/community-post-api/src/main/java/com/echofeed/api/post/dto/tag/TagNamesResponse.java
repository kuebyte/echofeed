package com.echofeed.api.post.dto.tag;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 按 ID 批量查询标签名称映射响应体（对应 {@code GET /api/v1/tags/names}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TagNamesResponse {

    /**
     * 标签 ID（十进制字符串键）到标签名称的映射表
     */
    @JsonProperty("names")
    private Map<String, String> names;
}
