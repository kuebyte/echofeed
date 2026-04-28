package com.echofeed.gateway.exception;

import com.echofeed.api.post.dto.common.PostApiResponse;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.trace.TraceContext;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.controller.GatewayResponses;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.vo.AdmissionBlockedVO;
import com.echofeed.gateway.vo.CommentEnvelopeVO;
import com.echofeed.gateway.vo.GatewayResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;

/**
 * 网关全局统一异常处理器：
 * <ul>
 *     <li>统一收口全部拦截器异常、业务异常、OpenFeign 下游异常与 Spring Boot 3.5 参数校验异常；</li>
 *     <li>按接口契约输出 {@link GatewayResponse}、{@link CommentEnvelopeVO} 或 4xx 透传 {@link PostApiResponse}；</li>
 *     <li>评论域路径严禁输出含请求正文的异常内容至日志，防止用户评论文本外泄。</li>
 * </ul>
 */
@Slf4j
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayExceptionHandler {

    /**
     * 下游 4xx 业务错误原样透传（如贡献榜 403 space_detail_forbidden 或帖子 400/403/404/409）。
     */
    @ExceptionHandler(DownstreamPassthroughException.class)
    public ResponseEntity<PostApiResponse<Void>> handleDownstreamPassthrough(DownstreamPassthroughException ex) {
        PostApiResponse<Void> body = PostApiResponse.<Void>builder()
                .code(ex.getCode())
                .message(ex.getMessage())
                .reason(ex.getReason())
                .build();
        return ResponseEntity.status(ex.getHttpStatus()).body(body);
    }

    /**
     * 评论、互动提醒与贡献榜代理异常（严格保留混合 HTTP 状态码与场景化文案）。
     */
    @ExceptionHandler(CommentGatewayException.class)
    public ResponseEntity<CommentEnvelopeVO<Void>> handleCommentGatewayException(
            HttpServletRequest request,
            CommentGatewayException ex
    ) {
        String path = request != null ? request.getRequestURI() : "";
        if (GatewayResponses.isCommentRequestPath(path)) {
            Integer retryAfterMs = ex.getRetryAfterMs() != null ? ex.getRetryAfterMs().intValue() : null;
            CommentEnvelopeVO<Void> body = CommentEnvelopeVO.error(
                    ex.getCode(),
                    ex.getMessage(),
                    ex.getReason(),
                    null,
                    retryAfterMs
            );
            return ResponseEntity.status(ex.getHttpStatus()).body(body);
        }
        CommentEnvelopeVO<Void> body = CommentEnvelopeVO.error(
                500,
                "服务暂时不可用",
                ex.getReason(),
                null,
                null
        );
        return ResponseEntity.status(500).body(body);
    }

    /**
     * 网关鉴权、频道准入门禁与评论开关门禁拦截异常。
     */
    @ExceptionHandler(GatewayAccessDeniedException.class)
    public ResponseEntity<GatewayResponse<AdmissionBlockedVO>> handleAccessDenied(
            GatewayAccessDeniedException ex
    ) {
        long serverTime = ex.getServerTime() != null ? ex.getServerTime() : Instant.now().getEpochSecond();
        GatewayResponse<AdmissionBlockedVO> body = GatewayResponse.error(
                ex.getEnvelopeStatus(),
                ex.getCode(),
                ex.getMessage(),
                ex.getAdmissionData(),
                ex.getReason(),
                TraceContext.currentRequestId(),
                serverTime
        );
        return ResponseEntity.ok(body);
    }

    /**
     * 投稿线索提交白名单业务异常。
     */
    @ExceptionHandler(ClueBusinessException.class)
    public ResponseEntity<GatewayResponse<Void>> handleClueException(ClueBusinessException ex) {
        ClueBusinessException.PublicClueError pub = ex.toPublicError();
        return ResponseEntity.ok(GatewayResponse.error(
                pub.code(),
                pub.code(),
                pub.message(),
                pub.reason(),
                TraceContext.currentRequestId()
        ));
    }

    /**
     * OpenFeign 下游调用异常兜底映射。
     */
    @ExceptionHandler(FeignDownstreamException.class)
    public ResponseEntity<?> handleFeignDownstream(HttpServletRequest request, FeignDownstreamException ex) {
        String path = request != null ? request.getRequestURI() : "";
        log.warn("网关 OpenFeign 下游异常 path={} methodKey={} status={} reason={}",
                path, ex.getMethodKey(), ex.getDownstreamStatus(), ex.getReason());
        if (GatewayResponses.isCommentRequestPath(path)) {
            return handleCommentGatewayException(request, CommentGatewayException.upstreamUnavailable());
        }
        return GatewayResponses.errorWithReason(
                CommunityConstants.CODE_SERVICE_UNAVAILABLE,
                "下游服务暂不可用",
                "upstream_unavailable"
        );
    }

    /**
     * 统一业务异常处理（覆盖所有通过 {@link BusinessException} 抛出的业务与依赖错误）。
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<GatewayResponse<Void>> handleBusinessException(
            HttpServletRequest request,
            BusinessException ex
    ) {
        String path = request != null ? request.getRequestURI() : "";
        log.warn("网关业务异常 path={} code={} reason={} msg={}", path, ex.getCode(), ex.getReason(), ex.getMessage());
        int envelopeStatus = CommunityConstants.CODE_BAD_REQUEST;
        if (ex.getErrorCode() instanceof GatewayErrorCode gatewayErrorCode) {
            envelopeStatus = gatewayErrorCode.getEnvelopeStatus();
        } else if (ex.getCode() == CommunityConstants.CODE_UNLOGIN) {
            envelopeStatus = CommunityConstants.CODE_UNAUTHORIZED;
        }
        return ResponseEntity.ok(GatewayResponse.error(
                envelopeStatus,
                ex.getCode(),
                ex.getMessage() != null ? ex.getMessage() : "服务内部异常",
                ex.getReason(),
                TraceContext.currentRequestId()
        ));
    }

    /**
     * 统一处理 Jakarta Bean Validation（@Valid / @Validated）、Spring Boot 3.5 方法级校验及绑定/反序列化异常。
     */
    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            HandlerMethodValidationException.class,
            ConstraintViolationException.class,
            BindException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMediaTypeNotSupportedException.class
    })
    public ResponseEntity<?> handleValidationAndBadRequest(HttpServletRequest request, Exception ex) {
        // 优先解包有界输入流在 JSON 反序列化期抛出的 413 超大包异常
        CommentGatewayException embeddedCommentEx = findCause(ex, CommentGatewayException.class);
        if (embeddedCommentEx != null) {
            return handleCommentGatewayException(request, embeddedCommentEx);
        }
        String path = request != null ? request.getRequestURI() : "";
        if (GatewayResponses.isCommentRequestPath(path)) {
            return handleCommentGatewayException(request, CommentGatewayException.ofReason("invalid_argument"));
        }
        String message = extractValidationMessage(ex);
        return GatewayResponses.errorWithReason(CommunityConstants.CODE_BAD_REQUEST, message, "invalid_params");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<GatewayResponse<Void>> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        return GatewayResponses.errorWithReason(CommunityConstants.CODE_BAD_REQUEST, "参数错误：图片大小超限", "image_too_large");
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<GatewayResponse<Void>> handleMultipartError(MultipartException ex) {
        return GatewayResponses.errorWithReason(CommunityConstants.CODE_BAD_REQUEST, "参数错误：请求体格式非法", "invalid_params");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<GatewayResponse<Void>> handleNotFound(NoResourceFoundException ex) {
        return ResponseEntity.status(404).body(GatewayResponse.error(404, 404, "资源不存在", "not_found", TraceContext.currentRequestId()));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<GatewayResponse<Void>> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(405).body(GatewayResponse.error(405, 405, "不支持的请求方法", "method_not_allowed", TraceContext.currentRequestId()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleUnexpected(HttpServletRequest request, Exception ex) {
        CommentGatewayException embeddedCommentEx = findCause(ex, CommentGatewayException.class);
        if (embeddedCommentEx != null) {
            return handleCommentGatewayException(request, embeddedCommentEx);
        }
        String path = request != null ? request.getRequestURI() : "";
        if (GatewayResponses.isCommentRequestPath(path)) {
            log.error("评论请求内部异常 path={} error_type={}", path, ex.getClass().getSimpleName());
            return ResponseEntity.status(500).body(CommentEnvelopeVO.error(500, "服务暂时不可用", "internal_error", null, null));
        }
        log.error("网关捕获未预期异常 path={}", path, ex);
        return GatewayResponses.errorWithReason(CommunityConstants.CODE_INTERNAL_ERROR, "服务内部异常", "internal_error");
    }

    private static String extractValidationMessage(Exception ex) {
        if (ex instanceof MethodArgumentNotValidException manve) {
            FieldError fieldError = manve.getBindingResult().getFieldError();
            if (fieldError != null && fieldError.getDefaultMessage() != null && !fieldError.getDefaultMessage().isBlank()) {
                return fieldError.getDefaultMessage();
            }
        } else if (ex instanceof BindException bindEx) {
            FieldError fieldError = bindEx.getBindingResult().getFieldError();
            if (fieldError != null && fieldError.getDefaultMessage() != null && !fieldError.getDefaultMessage().isBlank()) {
                return fieldError.getDefaultMessage();
            }
        } else if (ex instanceof ConstraintViolationException cve) {
            for (ConstraintViolation<?> violation : cve.getConstraintViolations()) {
                if (violation.getMessage() != null && !violation.getMessage().isBlank()) {
                    return violation.getMessage();
                }
            }
        } else if (ex instanceof HandlerMethodValidationException hmve) {
            if (!hmve.getAllErrors().isEmpty()) {
                String msg = hmve.getAllErrors().get(0).getDefaultMessage();
                if (msg != null && !msg.isBlank()) {
                    return msg;
                }
            }
        }
        return "参数错误：请求参数格式非法";
    }

    private static <T extends Throwable> T findCause(Throwable root, Class<T> targetType) {
        Throwable cursor = root;
        int depth = 0;
        while (cursor != null && depth < 16) {
            if (targetType.isInstance(cursor)) {
                return targetType.cast(cursor);
            }
            cursor = cursor.getCause();
            depth++;
        }
        return null;
    }
}
