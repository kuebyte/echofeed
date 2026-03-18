package com.echofeed.collector.dto;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单条埋点事件上报请求 DTO（对应 {@code POST /api/v1/events/report}）。
 * <p>
 * 经由自定义 {@code EventPayloadHttpMessageConverter} 对输入流单次反序列化得到无损 {@link JsonNode}
 * （严格保留 64 位整数精度与任意扩展字段），同时支持标准 {@code @JsonAnyGetter}/{@code @JsonAnySetter} 视图。
 */
@Data
@NoArgsConstructor
public class SingleEventReportDTO {

    /**
     * 单次流反序列化后的原始事件 JSON 节点（不可为空；显式 JSON {@code null} 以 {@code NullNode} 表示）
     */
    @JsonIgnore
    @NotNull(message = "单条埋点事件载荷不能为空")
    private JsonNode payload;

    /**
     * 动态扩展属性视图（支持任意埋点字段透传与 OpenAPI 文档模型展示）
     */
    private Map<String, Object> extraFields = new LinkedHashMap<>();

    /**
     * 基于单次解析后的 JSON 节点构造单条事件请求 DTO。
     */
    public static SingleEventReportDTO of(JsonNode payload) {
        SingleEventReportDTO dto = new SingleEventReportDTO();
        dto.setPayload(payload);
        return dto;
    }

    @JsonAnyGetter
    public Map<String, Object> getExtraFields() {
        return extraFields;
    }

    @JsonAnySetter
    public void putExtraField(String key, Object value) {
        if (key != null) {
            this.extraFields.put(key, value);
        }
    }
}
