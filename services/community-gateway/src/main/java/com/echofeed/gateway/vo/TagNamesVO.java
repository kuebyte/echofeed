package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 社区顶层标签名称列表视图（对应 {@code GET /api/v1/community/tags/names}）。
 */
public record TagNamesVO(@JsonProperty("names") List<TagNameItemVO> names) {
}
