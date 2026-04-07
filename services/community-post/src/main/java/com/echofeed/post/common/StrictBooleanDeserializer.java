package com.echofeed.post.common;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;

import java.io.IOException;

/**
 * 严格布尔反序列化器：仅接受原生 JSON {@code true}/{@code false}，显式传入 {@code null}、字符串或数字一律拒绝，
 * 未传字段时保持 Java 属性默认值 {@code null}。
 */
public class StrictBooleanDeserializer extends JsonDeserializer<Boolean> {

    @Override
    public Boolean deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        JsonToken token = p.currentToken();
        if (token == JsonToken.VALUE_TRUE) {
            return Boolean.TRUE;
        }
        if (token == JsonToken.VALUE_FALSE) {
            return Boolean.FALSE;
        }
        throw MismatchedInputException.from(p, Boolean.class, "布尔字段仅接受 true 或 false");
    }

    @Override
    public Boolean getNullValue(DeserializationContext ctxt) throws MismatchedInputException {
        throw MismatchedInputException.from(ctxt.getParser(), Boolean.class, "布尔字段不允许显式传入 null");
    }
}
