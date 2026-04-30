package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 通用布尔操作成功回执视图。
 */
public record SuccessVO(@JsonProperty("success") boolean success) {

    public static SuccessVO ok() {
        return new SuccessVO(true);
    }
}
