package com.echofeed.post.comment.interceptor;

import com.echofeed.api.post.response.CommentResponse;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.controller.AdminCommentController;
import com.echofeed.post.comment.controller.InternalCommentController;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.io.IOException;
import java.io.OutputStream;

/**
 * 评论接口响应体 4 MiB 硬上限守卫：
 * 使用零堆内存分配计数流估算序列化后 JSON 字节数，超限时对精准定位返回 {@code locate_too_complex}（400），
 * 其余接口返回 {@code internal_error}（500）。
 */
@SuppressWarnings({"deprecation", "removal"})
@RestControllerAdvice(assignableTypes = {InternalCommentController.class, AdminCommentController.class})
public class CommentResponseSizeAdvice implements ResponseBodyAdvice<Object> {

    private final ObjectMapper objectMapper;

    public CommentResponseSizeAdvice(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(
            Object body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response
    ) {
        if (body instanceof CommentResponse<?> cr && cr.getCode() == 0) {
            enforceMaxBytes(body, CommentActorContext.currentOperation());
        }
        return body;
    }

    /**
     * 校验待序列化响应体的 UTF-8 JSON 字节大小是否超过 4 MiB 上限。
     */
    public void enforceMaxBytes(Object body, CommentOperationType operation) {
        CountingOutputStream counter = new CountingOutputStream(CommentConstants.MAX_RESPONSE_BYTES);
        try {
            objectMapper.writeValue(counter, body);
        } catch (ResponseBudgetExceededException ex) {
            if (operation != null && operation.isLocateBudgetError()) {
                throw CommentErrorCode.LOCATE_TOO_COMPLEX.toException();
            }
            throw CommentErrorCode.INTERNAL_ERROR.toException();
        } catch (IOException ex) {
            throw CommentErrorCode.INTERNAL_ERROR.toException(ex);
        }
    }

    private static final class CountingOutputStream extends OutputStream {

        private final int limit;
        private int count;

        private CountingOutputStream(int limit) {
            this.limit = limit;
        }

        @Override
        public void write(int b) {
            count++;
            if (count > limit) {
                throw new ResponseBudgetExceededException();
            }
        }

        @Override
        public void write(byte[] b, int off, int len) {
            count += len;
            if (count > limit) {
                throw new ResponseBudgetExceededException();
            }
        }
    }

    private static final class ResponseBudgetExceededException extends RuntimeException {
        private ResponseBudgetExceededException() {
            super(null, null, false, false);
        }
    }
}
