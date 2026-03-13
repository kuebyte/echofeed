package com.echofeed.api.post.dto.common;

import io.github.kuebyte.base.core.json.StringIdDeserializer;
import io.github.kuebyte.base.core.json.StringIdSerializer;
import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 专用于 {@code JsonNullable<Long>} 三态 64 位整数 ID 字段的 Jackson 组合注解：
 * <ul>
 *     <li>键缺失：反序列化为 {@code JsonNullable.undefined()}，序列化时省略该键；</li>
 *     <li>显式 {@code null}：反序列化为 {@code JsonNullable.of(null)}，序列化时显式输出 {@code null}；</li>
 *     <li>数值或字符串 ID：反序列化兼容 String 与 Number，序列化时强制输出为 JSON String 防精度丢失。</li>
 * </ul>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@JacksonAnnotationsInside
@JsonInclude(JsonInclude.Include.NON_ABSENT)
@JsonSerialize(contentUsing = StringIdSerializer.class)
@JsonDeserialize(contentUsing = StringIdDeserializer.class)
public @interface JsonNullableStringId {
}
