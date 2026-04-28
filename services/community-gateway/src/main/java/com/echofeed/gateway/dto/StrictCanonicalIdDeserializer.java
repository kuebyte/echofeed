package com.echofeed.gateway.dto;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

/**
 * 严格规范 64 位整数 ID 反序列化器（用于评论域 DTO）：
 * <ul>
 *     <li>接受 JSON 整型（直接按 long 无损读取，不经过 float64）；</li>
 *     <li>接受严格规范的十进制字符串（无前导零、无正号、无前后空白，如 {@code "9007199254740993"}）；</li>
 *     <li>拒绝非规范字符串（如 {@code "+1001"}、{@code "0012"}、{@code " 42 "}）、浮点、布尔与溢出值。</li>
 * </ul>
 */
public class StrictCanonicalIdDeserializer extends JsonDeserializer<Long> {

    @Override
    public Long deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        JsonToken token = p.currentToken();
        if (token == null || token == JsonToken.VALUE_NULL) {
            return null;
        }
        if (token == JsonToken.VALUE_NUMBER_INT) {
            JsonParser.NumberType numberType = p.getNumberType();
            if (numberType != JsonParser.NumberType.INT && numberType != JsonParser.NumberType.LONG) {
                return (Long) ctxt.handleUnexpectedToken(Long.class, p);
            }
            return p.getLongValue();
        }
        if (token == JsonToken.VALUE_STRING) {
            String raw = p.getText();
            Long parsed = parseCanonicalInt64(raw);
            if (parsed == null) {
                return (Long) ctxt.handleWeirdStringValue(Long.class, raw, "非规范 64 位整数字符串 ID");
            }
            return parsed;
        }
        return (Long) ctxt.handleUnexpectedToken(Long.class, p);
    }

    /**
     * 校验字符串是否为严格规范的十进制 64 位整数（无空白、无前导零、无正号）。
     */
    public static Long parseCanonicalInt64(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            long value = Long.parseLong(raw);
            return Long.toString(value).equals(raw) ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
