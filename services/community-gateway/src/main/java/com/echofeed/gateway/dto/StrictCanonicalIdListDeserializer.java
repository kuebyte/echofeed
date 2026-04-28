package com.echofeed.gateway.dto;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 严格规范 64 位整数 ID 数组反序列化器（用于评论摘要与互动提醒批量已读 DTO）：
 * 仅允许 JSON 整型与严格规范的十进制数字字符串，拒绝 {@code null} 元素与非规范字符串。
 */
public class StrictCanonicalIdListDeserializer extends JsonDeserializer<List<Long>> {

    private static final StrictCanonicalIdDeserializer ELEMENT_DESERIALIZER = new StrictCanonicalIdDeserializer();

    @Override
    public List<Long> deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        JsonToken token = p.currentToken();
        if (token == null || token == JsonToken.VALUE_NULL) {
            return null;
        }
        if (token != JsonToken.START_ARRAY) {
            @SuppressWarnings("unchecked")
            List<Long> fallback = (List<Long>) ctxt.handleUnexpectedToken(List.class, p);
            return fallback;
        }
        List<Long> result = new ArrayList<>();
        while (p.nextToken() != JsonToken.END_ARRAY) {
            if (p.currentToken() == JsonToken.VALUE_NULL) {
                ctxt.handleUnexpectedToken(Long.class, p);
            }
            Long value = ELEMENT_DESERIALIZER.deserialize(p, ctxt);
            result.add(value);
        }
        return result;
    }
}
