package com.echofeed.post.comment.exception;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.api.post.response.CommentResponse;
import io.github.kuebyte.base.security.context.UserContextHolder;
import com.echofeed.post.comment.controller.AdminCommentController;
import com.echofeed.post.comment.controller.InternalCommentController;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.interceptor.CommentActorContext;
import com.echofeed.post.comment.interceptor.CommentAuthInterceptor;
import com.echofeed.post.comment.util.CommentResponses;
import jakarta.validation.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 评论子域专属异常处理器：
 * <ul>
 *     <li>通过 {@code assignableTypes} 精准限定仅接管 {@link InternalCommentController} 与 {@link AdminCommentController}，
 *         优先级 {@code Ordered.HIGHEST_PRECEDENCE} 严格位于 {@code PostExceptionHandler} 之前且互不冲突；</li>
 *     <li>统一收编 {@link BusinessException}（含 {@link CommentErrorCode}）、请求体超限异常与 Spring MVC 校验异常，
 *         严格按评论冻结的混合 HTTP 状态码与 {@link CommentResponse} 驼峰信封输出，并补记失败监控指标。</li>
 * </ul>
 */
@Slf4j
@SuppressWarnings({"deprecation", "removal"})
@RestControllerAdvice(assignableTypes = {InternalCommentController.class, AdminCommentController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class CommentControllerAdvice {

    private final CommentAuthInterceptor authInterceptor;

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<CommentResponse<Void>> handleBusinessException(BusinessException ex) {
        CommentErrorCode errorCode = resolveCommentErrorCode(ex);
        return buildErrorResponse(errorCode, ex.getRetryAfterMs());
    }

    @ExceptionHandler(CommentRequestTooLargeException.class)
    public ResponseEntity<CommentResponse<Void>> handleRequestTooLarge(CommentRequestTooLargeException ex) {
        return buildErrorResponse(CommentErrorCode.REQUEST_TOO_LARGE, null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<CommentResponse<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof CommentRequestTooLargeException) {
                return buildErrorResponse(CommentErrorCode.REQUEST_TOO_LARGE, null);
            }
            if (cursor instanceof BusinessException be) {
                return handleBusinessException(be);
            }
            cursor = cursor.getCause();
        }
        return buildErrorResponse(CommentErrorCode.INVALID_ARGUMENT, null);
    }

    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            BindException.class,
            HandlerMethodValidationException.class,
            ConstraintViolationException.class,
            MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMediaTypeNotSupportedException.class
    })
    public ResponseEntity<CommentResponse<Void>> handleValidationAndBinding(Exception ex) {
        return buildErrorResponse(CommentErrorCode.INVALID_ARGUMENT, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<CommentResponse<Void>> handleUnexpected(Exception ex) {
        CommentActorContext.RequestState state = CommentActorContext.get();
        log.error("评论接口未预期异常 operation={}, scene={}, requestId={}",
                state != null ? state.getOperation() : null,
                state != null ? state.getScene() : null,
                state != null ? state.getRequestId() : null,
                ex);
        return buildErrorResponse(CommentErrorCode.INTERNAL_ERROR, null);
    }

    private ResponseEntity<CommentResponse<Void>> buildErrorResponse(CommentErrorCode errorCode, Long retryAfterMs) {
        CommentActorContext.RequestState state = CommentActorContext.get();
        CommentOperationType operation = state != null ? state.getOperation() : null;
        String requestId = state != null ? state.getRequestId() : null;
        CommentErrorCode.ResolvedError resolved = errorCode.resolveFor(operation, retryAfterMs);

        if (authInterceptor != null && state != null) {
            authInterceptor.recordErrorMetric(state, resolved.reason());
        }
        // preHandle 阶段抛错不会触发 afterCompletion，此处立即清理线程上下文防污染
        if (state != null && !state.isPreHandleCompleted()) {
            CommentActorContext.clear();
            UserContextHolder.clear();
        }

        CommentResponse<Void> body = CommentResponses.error(
                resolved.code(),
                resolved.message(),
                resolved.reason(),
                resolved.retryAfterMs(),
                requestId
        );
        return ResponseEntity.status(resolved.httpStatus()).body(body);
    }

    private static CommentErrorCode resolveCommentErrorCode(BusinessException ex) {
        if (ex.getErrorCode() instanceof CommentErrorCode cec) {
            return cec;
        }
        CommentErrorCode byReason = CommentErrorCode.fromReason(ex.getReason());
        return byReason != null ? byReason : CommentErrorCode.INTERNAL_ERROR;
    }
}
