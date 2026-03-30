package com.echofeed.pool.mq.dto;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;
import java.util.Locale;

/**
 * 容错布尔反序列化器：兼容 {@code true/false/"true"/"false"/1/0/"1"/"0"/null}，未知形式回落为 {@code false}。
 */
public class FlexibleBooleanDeserializer extends JsonDeserializer<Boolean> {

    @Override
    public Boolean deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        JsonToken token = p.currentToken();
        if (token == null || token == JsonToken.VALUE_NULL) {
            return Boolean.FALSE;
        }
        if (token == JsonToken.VALUE_TRUE) {
            return Boolean.TRUE;
        }
        if (token == JsonToken.VALUE_FALSE) {
            return Boolean.FALSE;
        }
        if (token == JsonToken.VALUE_NUMBER_INT) {
            return p.getIntValue() == 1;
        }
        if (token == JsonToken.VALUE_STRING) {
            String raw = p.getText();
            if (raw == null) {
                return Boolean.FALSE;
            }
            String lower = raw.trim().toLowerCase(Locale.ROOT);
            return "true".equals(lower) || "1".equals(lower);
        }
        return Boolean.FALSE;
    }
}
