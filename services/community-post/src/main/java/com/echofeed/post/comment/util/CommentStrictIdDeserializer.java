package com.echofeed.post.comment.util;

import com.echofeed.post.comment.enums.CommentErrorCode;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.util.AccessPattern;
import org.openapitools.jackson.nullable.JsonNullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 评论接口 64 位整数 ID 兼容反序列化器：
 * 同时兼容 JSON 整数与纯数字 JSON 字符串（防前端大整数精度丢失），并配合 {@link JsonNullable}
 * 精准区分 {@code comment-pin} 中“键缺失报 400”与“显式 {@code null} 取消置顶”。
 */
public final class CommentStrictIdDeserializer {

    private static final Pattern PURE_DIGITS = Pattern.compile("^\\d+$");

    private CommentStrictIdDeserializer() {
    }

    /**
     * 严格解析正整数 64 位 ID（要求 {@code > 0}，拒绝显式 {@code null}）。
     */
    public static final class PositiveLong extends JsonDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            return parseInt64(p, false);
        }

        @Override
        public AccessPattern getNullAccessPattern() {
            return AccessPattern.DYNAMIC;
        }

        @Override
        public Long getNullValue(DeserializationContext ctxt) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
    }

    /**
     * 严格解析非负 64 位整数（要求 {@code >= 0}，拒绝显式 {@code null}）。
     */
    public static final class NonNegativeLong extends JsonDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            return parseInt64(p, true);
        }

        @Override
        public AccessPattern getNullAccessPattern() {
            return AccessPattern.DYNAMIC;
        }

        @Override
        public Long getNullValue(DeserializationContext ctxt) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
    }

    /**
     * 严格解析可显式传 {@code null} 的正整数 ID（{@link JsonNullable} 三态契约）：
     * 键缺失保持 {@link JsonNullable#undefined()}；显式 {@code null} 解析为 {@code JsonNullable.of(null)}；
     * 其余值仅接受正整数或其纯数字字符串形态。
     */
    public static final class NullablePositiveLong extends JsonDeserializer<JsonNullable<Long>> {
        @Override
        public JsonNullable<Long> deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() == JsonToken.VALUE_NULL) {
                return JsonNullable.of(null);
            }
            return JsonNullable.of(parseInt64(p, false));
        }

        @Override
        public AccessPattern getNullAccessPattern() {
            return AccessPattern.CONSTANT;
        }

        @Override
        public JsonNullable<Long> getNullValue(DeserializationContext ctxt) {
            return JsonNullable.of(null);
        }
    }

    /**
     * 严格解析正整数 64 位 ID 数组（拒绝非数组、显式 {@code null} 或非法元素）。
     */
    public static final class PositiveLongList extends JsonDeserializer<List<Long>> {
        @Override
        public List<Long> deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() != JsonToken.START_ARRAY) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
            List<Long> ids = new ArrayList<>();
            while (p.nextToken() != JsonToken.END_ARRAY) {
                ids.add(parseInt64(p, false));
            }
            return ids;
        }

        @Override
        public AccessPattern getNullAccessPattern() {
            return AccessPattern.DYNAMIC;
        }

        @Override
        public List<Long> getNullValue(DeserializationContext ctxt) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
    }

    /**
     * 严格解析正整数 {@code Integer}（兼容 JSON 整型与纯数字字符串，拒绝 {@code null} 与非正数）。
     */
    public static final class PositiveInt extends JsonDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            long value = parseInt64(p, false);
            if (value > Integer.MAX_VALUE) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
            return (int) value;
        }

        @Override
        public AccessPattern getNullAccessPattern() {
            return AccessPattern.DYNAMIC;
        }

        @Override
        public Integer getNullValue(DeserializationContext ctxt) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
    }

    /**
     * 严格解析 JSON 字符串（拒绝隐式数字/布尔转字符串及显式 {@code null}）。
     */
    public static final class StrictString extends JsonDeserializer<String> {
        @Override
        public String deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() != JsonToken.VALUE_STRING) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
            return p.getText();
        }

        @Override
        public AccessPattern getNullAccessPattern() {
            return AccessPattern.DYNAMIC;
        }

        @Override
        public String getNullValue(DeserializationContext ctxt) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
    }

    private static long parseInt64(JsonParser p, boolean allowZero) throws IOException {
        JsonToken token = p.currentToken();
        long value;
        if (token == JsonToken.VALUE_NUMBER_INT) {
            JsonParser.NumberType numberType = p.getNumberType();
            if (numberType != JsonParser.NumberType.INT && numberType != JsonParser.NumberType.LONG) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
            value = p.getLongValue();
        } else if (token == JsonToken.VALUE_STRING) {
            String text = p.getText();
            if (text == null || text.isEmpty() || !PURE_DIGITS.matcher(text).matches()) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
            try {
                value = Long.parseLong(text);
            } catch (NumberFormatException ex) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
        } else {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        if (value < 0L || (!allowZero && value == 0L)) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        return value;
    }
}
