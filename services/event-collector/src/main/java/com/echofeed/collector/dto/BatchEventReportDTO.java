package com.echofeed.collector.dto;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 批量埋点事件上报混合请求 DTO（对应 {@code POST /api/v1/events/batch} 与 {@code POST /api/v1/events/duration/batch}）。
 * <p>
 * 兼容裸数组 {@code [{...}]}、包裹对象 {@code {"events":[...]}} / {@code {"data":[...]}} 以及 {@code null} 空批次，
 * 并通过单次流反序列化与 Jakarta Bean Validation {@code @Valid} 校验彻底消除重复解析。
 */
@Data
@NoArgsConstructor
public class BatchEventReportDTO {

    /**
     * 解析并归一化后的批量事件 JSON 节点列表（空批次为空列表，非空集合）
     */
    @NotNull(message = "批量事件列表不能为空")
    private List<JsonNode> events = Collections.emptyList();

    /**
     * 扩展兼容字段视图（如 {@code data} 或自定义透传元数据）
     */
    private Map<String, Object> extraFields = new LinkedHashMap<>();

    /**
     * 标记当前批量载荷顶层结构是否符合契约（裸数组、包含 events/data 数组的包裹对象或 null）
     */
    @JsonIgnore
    private boolean validFormat = true;

    /**
     * 顶层结构非法时的错误说明，仅用于内部日志诊断
     */
    @JsonIgnore
    private String formatError;

    /**
     * 构造格式合法的批量事件 DTO。
     */
    public static BatchEventReportDTO valid(List<JsonNode> events) {
        BatchEventReportDTO dto = new BatchEventReportDTO();
        dto.setEvents(events != null ? Collections.unmodifiableList(new ArrayList<>(events)) : Collections.emptyList());
        dto.setValidFormat(true);
        return dto;
    }

    /**
     * 构造格式非法的批量事件 DTO，交由控制器 {@code @Valid} 统一触发 JSR-303 参数校验失败响应。
     */
    public static BatchEventReportDTO invalid(String formatError) {
        BatchEventReportDTO dto = new BatchEventReportDTO();
        dto.setEvents(Collections.emptyList());
        dto.setValidFormat(false);
        dto.setFormatError(formatError);
        return dto;
    }

    /**
     * JSR-303 校验方法：确保批量请求体满足裸数组、{@code {"events":[...]}}、{@code {"data":[...]}} 或 {@code null} 契约。
     */
    @JsonIgnore
    @AssertTrue(message = "批量事件请求体格式无效")
    public boolean isBatchFormatValid() {
        return validFormat;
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
