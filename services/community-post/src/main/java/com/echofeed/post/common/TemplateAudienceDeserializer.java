package com.echofeed.post.common;

import com.echofeed.post.enums.TargetAudience;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;
import java.util.Locale;

/**
 * 模板组投放对象强类型反序列化器：兼容数字（{@code 1}/{@code 2}）及字符串（{@code "1"}/{@code "2"}/{@code "discover"}/{@code "featured"}），
 * 消除 DTO 中裸 {@code Object targetAudience} 弱类型字段；非法值映射为 {@code -1} 由业务层统一返回领域错误码。
 */
public class TemplateAudienceDeserializer extends JsonDeserializer<Integer> {

    /**
     * 非法投放对象哨兵值，交由 Service 抛出精确的 {@code TEMPLATE_GROUP_INVALID_AUDIENCE} 错误码。
     */
    public static final int INVALID_SENTINEL = -1;

    @Override
    public Integer deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        JsonToken token = p.currentToken();
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        if (token == JsonToken.VALUE_NUMBER_INT) {
            return p.getIntValue();
        }
        if (token == JsonToken.VALUE_STRING) {
            return parseString(p.getText());
        }
        return INVALID_SENTINEL;
    }

    /**
     * 将字符串形式的投放对象解析为受众编码（空串返回 {@code null}，未知值返回 {@link #INVALID_SENTINEL}）。
     */
    public static Integer parseString(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if ("discover".equals(normalized) || "1".equals(normalized)) {
            return TargetAudience.DISCOVER.getCode();
        }
        if ("featured".equals(normalized) || "2".equals(normalized)) {
            return TargetAudience.FEATURED.getCode();
        }
        try {
            return Integer.parseInt(normalized);
        } catch (NumberFormatException ex) {
            return INVALID_SENTINEL;
        }
    }
}
