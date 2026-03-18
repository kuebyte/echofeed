package com.echofeed.collector.vo;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Collections;
import java.util.Map;

/**
 * 对外埋点上报成功响应的空对象占位 VO（序列化为标准空 JSON 对象 {@code {}}），
 * 消除泛型强转与控制器层返回裸 Map 的问题。
 */
public final class EmptyPayloadVO {

    /**
     * 全局复用不可变空对象单例
     */
    public static final EmptyPayloadVO INSTANCE = new EmptyPayloadVO();

    private EmptyPayloadVO() {
    }

    /**
     * 序列化为空 JSON 对象 {@code {}}，100% 保持外部前端埋点上报接口契约。
     */
    @JsonValue
    public Map<String, Object> asJsonObject() {
        return Collections.emptyMap();
    }
}
