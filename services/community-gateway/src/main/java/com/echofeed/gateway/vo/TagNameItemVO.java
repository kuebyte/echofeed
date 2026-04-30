package com.echofeed.gateway.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 社区顶层标签名称单条视图（64 位 ID 统一字符串化）。
 */
public record TagNameItemVO(
        @JsonProperty("id") @JsonStringId Long id,
        @JsonProperty("name") String name
) {
}
