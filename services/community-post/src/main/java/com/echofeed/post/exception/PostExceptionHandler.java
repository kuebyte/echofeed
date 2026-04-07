package com.echofeed.post.exception;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.common.PostResponse;
import com.echofeed.post.enums.PostErrorCode;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

/**
 * community-post 全局异常处理器（高优先级，位于 {@code CommentExceptionHandler} 之后、{@code base-core-starter} 默认处理器之前），
 * 统一将 {@link BusinessException} 及 Spring MVC 参数/反序列化异常映射为标准 {@link PostResponse} 错误信封。
 */
@Slf4j
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE + 50)
public class PostExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<PostResponse<Void>> handleBusinessException(BusinessException ex) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.getHttpStatus());
        if (ex.getRetryAfterMs() != null && ex.getRetryAfterMs() > 0L) {
            long retryAfterSeconds = Math.max(1L, (ex.getRetryAfterMs() + 999L) / 1000L);
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        }
        return builder.body(PostResponse.error(ex.getCode(), ex.getMessage(), ex.getReason()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<PostResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + (fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "参数非法"))
                .collect(Collectors.joining("; "));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(PostResponse.error(PostErrorCode.PARAM_INVALID.getCode(), msg.isEmpty() ? "参数错误" : msg));
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<PostResponse<Void>> handleBindException(BindException ex) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + (fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "参数非法"))
                .collect(Collectors.joining("; "));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(PostResponse.error(PostErrorCode.PARAM_INVALID.getCode(), msg.isEmpty() ? "参数错误" : msg));
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<PostResponse<Void>> handleMethodValidation(HandlerMethodValidationException ex) {
        String msg = ex.getAllErrors().stream()
                .map(err -> err.getDefaultMessage() != null ? err.getDefaultMessage() : "参数非法")
                .collect(Collectors.joining("; "));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(PostResponse.error(PostErrorCode.PARAM_INVALID.getCode(), msg.isEmpty() ? "参数错误" : msg));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<PostResponse<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        String msg = ex.getConstraintViolations().stream()
                .map(v -> v.getMessage() != null ? v.getMessage() : "参数非法")
                .collect(Collectors.joining("; "));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(PostResponse.error(PostErrorCode.PARAM_INVALID.getCode(), msg.isEmpty() ? "参数错误" : msg));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<PostResponse<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        log.debug("请求体 JSON 解析失败: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(PostResponse.error(PostErrorCode.PARAM_INVALID.getCode(), "请求体 JSON 格式错误"));
    }

    @ExceptionHandler({
            MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<PostResponse<Void>> handleParamBinding(Exception ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(PostResponse.error(PostErrorCode.PARAM_INVALID.getCode(), "请求参数缺失或类型无效"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<PostResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(PostResponse.error(HttpStatus.METHOD_NOT_ALLOWED.value(), "不支持的请求方法"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<PostResponse<Void>> handleIllegalArgument(IllegalArgumentException ex) {
        String msg = (ex.getMessage() != null && !ex.getMessage().isBlank()) ? ex.getMessage() : "参数错误";
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(PostResponse.error(PostErrorCode.PARAM_INVALID.getCode(), msg));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<PostResponse<Void>> handleUnexpected(Exception ex) {
        log.error("community-post 未预期异常", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(PostResponse.error(PostErrorCode.SYSTEM_ERROR.getCode(), "系统错误"));
    }
}
