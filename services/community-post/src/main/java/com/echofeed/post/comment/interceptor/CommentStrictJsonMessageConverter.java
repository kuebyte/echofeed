package com.echofeed.post.comment.interceptor;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.comment.dto.AdminManageListReqDTO;
import com.echofeed.post.comment.dto.EmptyCommentReqDTO;
import com.echofeed.post.comment.dto.StrictCommentReqDTO;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.exception.CommentRequestTooLargeException;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.openapitools.jackson.nullable.JsonNullableModule;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 评论子域专用严格 JSON 请求反序列化消息转换器：
 * <ul>
 *     <li>仅拦截 {@link StrictCommentReqDTO} 子类入参，对帖子与积分等其他子域完全零侵入；</li>
 *     <li>启用 Jackson 原生 {@code STRICT_DUPLICATE_DETECTION} 与 {@code FAIL_ON_TRAILING_TOKENS}，
 *         无需手读 {@code HttpServletRequest} 即可 100% 保留重复键拦截、尾随 JSON 拦截、64 KiB 上限与三态 {@code JsonNullable}；</li>
 *     <li>兼容可选空请求体（如 {@code read-all}、管理端 {@code /list}、{@code /scene-setting} 允许空串或纯空白体）。</li>
 * </ul>
 */
public class CommentStrictJsonMessageConverter extends MappingJackson2HttpMessageConverter {

    private final CommentSettingsManager settingsManager;

    public CommentStrictJsonMessageConverter(ObjectMapper baseObjectMapper, CommentSettingsManager settingsManager) {
        super(buildStrictMapper(baseObjectMapper));
        this.settingsManager = settingsManager;
        setSupportedMediaTypes(List.of(
                MediaType.APPLICATION_JSON,
                new MediaType("application", "*+json"),
                MediaType.APPLICATION_OCTET_STREAM,
                MediaType.TEXT_PLAIN
        ));
    }

    @Override
    public boolean canRead(Class<?> clazz, MediaType mediaType) {
        return StrictCommentReqDTO.class.isAssignableFrom(clazz) && canRead(mediaType);
    }

    @Override
    public boolean canRead(Type type, Class<?> contextClass, MediaType mediaType) {
        JavaType javaType = getJavaType(type, contextClass);
        return StrictCommentReqDTO.class.isAssignableFrom(javaType.getRawClass()) && canRead(mediaType);
    }

    @Override
    public boolean canWrite(Class<?> clazz, MediaType mediaType) {
        return false;
    }

    @Override
    public boolean canWrite(Type type, Class<?> clazz, MediaType mediaType) {
        return false;
    }

    @Override
    public Object read(Type type, Class<?> contextClass, HttpInputMessage inputMessage)
            throws IOException, HttpMessageNotReadableException {
        JavaType javaType = getJavaType(type, contextClass);
        return readStrict(javaType, inputMessage);
    }

    @Override
    protected Object readInternal(Class<?> clazz, HttpInputMessage inputMessage)
            throws IOException, HttpMessageNotReadableException {
        return readStrict(getJavaType(clazz, null), inputMessage);
    }

    private Object readStrict(JavaType javaType, HttpInputMessage inputMessage) throws IOException {
        int maxBytes = settingsManager != null ? settingsManager.requestBodyMaxBytes() : 65_536;
        byte[] rawBytes = readBoundedBytes(inputMessage.getBody(), maxBytes);
        String trimmed = new String(rawBytes, StandardCharsets.UTF_8).trim();
        Class<?> rawClass = javaType.getRawClass();

        if (trimmed.isEmpty()) {
            if (rawClass == EmptyCommentReqDTO.class) {
                return new EmptyCommentReqDTO();
            }
            if (rawClass == AdminManageListReqDTO.class) {
                return new AdminManageListReqDTO();
            }
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }

        try {
            Object parsed = getObjectMapper().readValue(rawBytes, javaType);
            if (parsed == null) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
            return parsed;
        } catch (BusinessException | CommentRequestTooLargeException ex) {
            throw ex;
        } catch (Exception ex) {
            Throwable cause = unwrapKnownCause(ex);
            if (cause instanceof CommentRequestTooLargeException tooLarge) {
                throw tooLarge;
            }
            if (cause instanceof BusinessException be) {
                throw be;
            }
            throw new HttpMessageNotReadableException("评论请求体 JSON 解析失败", ex, inputMessage);
        }
    }

    private static byte[] readBoundedBytes(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(maxBytes, 1024));
        byte[] buf = new byte[4096];
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new CommentRequestTooLargeException(maxBytes);
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static Throwable unwrapKnownCause(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof CommentRequestTooLargeException || cursor instanceof BusinessException) {
                return cursor;
            }
            cursor = cursor.getCause();
        }
        return null;
    }

    private static ObjectMapper buildStrictMapper(ObjectMapper base) {
        ObjectMapper copy = base != null ? base.copy() : new ObjectMapper();
        copy.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        copy.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        copy.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        copy.registerModule(new JsonNullableModule());
        return copy;
    }
}
