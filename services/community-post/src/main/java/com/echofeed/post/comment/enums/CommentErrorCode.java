package com.echofeed.post.comment.enums;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.exception.IErrorCode;
import com.echofeed.post.comment.constant.CommentConstants;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 评论子域统一错误码枚举（实现 {@link IErrorCode}，收编原 {@code CommentException}，
 * 严格冻结评论对外混合 HTTP 200 状态码、业务码与机器可读 {@code reason} 契约）。
 */
@Getter
@RequiredArgsConstructor
public enum CommentErrorCode implements IErrorCode {

    // -------- 参数与协议类（HTTP 200，业务码 400 / 413） --------
    INVALID_ARGUMENT(400, HttpStatus.OK.value(), "请求参数不正确", CommentConstants.REASON_INVALID_ARGUMENT),
    INVALID_CONTENT(400, HttpStatus.OK.value(), "请求参数不正确", CommentConstants.REASON_INVALID_CONTENT),
    INVALID_SCENE(400, HttpStatus.OK.value(), "请求参数不正确", CommentConstants.REASON_INVALID_SCENE),
    INVALID_CURSOR(400, HttpStatus.OK.value(), "请求参数不正确", CommentConstants.REASON_INVALID_CURSOR),
    CURSOR_EXPIRED(400, HttpStatus.OK.value(), "操作失败，请刷新后重试", CommentConstants.REASON_CURSOR_EXPIRED),
    REQUEST_TOO_LARGE(413, HttpStatus.OK.value(), "请求内容过大", CommentConstants.REASON_REQUEST_TOO_LARGE),
    LOCATE_TOO_COMPLEX(400, HttpStatus.OK.value(), "操作失败，请刷新后重试", CommentConstants.REASON_LOCATE_TOO_COMPLEX),

    // -------- 认证与权限类（HTTP 401 / 403） --------
    UNAUTHENTICATED(401, HttpStatus.UNAUTHORIZED.value(), "请重新登录", CommentConstants.REASON_UNAUTHENTICATED),
    PERMISSION_DENIED(403, HttpStatus.FORBIDDEN.value(), "暂无操作权限", CommentConstants.REASON_PERMISSION_DENIED),
    SCENE_DISABLED(403, HttpStatus.FORBIDDEN.value(), "暂无操作权限", CommentConstants.REASON_SCENE_DISABLED),

    // -------- 限流与并发争用类（HTTP 200，业务码 429） --------
    RATE_LIMITED(429, HttpStatus.OK.value(), "操作频繁，请稍后重试", CommentConstants.REASON_RATE_LIMITED),
    BUSY_RETRY_LATER(429, HttpStatus.OK.value(), "操作频繁，请稍后重试", CommentConstants.REASON_BUSY_RETRY_LATER),

    // -------- 幂等与状态冲突类（HTTP 200，业务码 409） --------
    IDEMPOTENCY_CONFLICT(409, HttpStatus.OK.value(), "数据已发生变化，请刷新后重试", CommentConstants.REASON_IDEMPOTENCY_CONFLICT),
    PIN_CONFLICT(409, HttpStatus.OK.value(), "数据已发生变化，请刷新后重试", CommentConstants.REASON_PIN_CONFLICT),
    VERSION_CONFLICT(409, HttpStatus.OK.value(), "数据已发生变化，请刷新后重试", CommentConstants.REASON_VERSION_CONFLICT),
    OPPORTUNITY_CONSUMED(409, HttpStatus.OK.value(), "你已经参与过该帖评论", CommentConstants.REASON_OPPORTUNITY_CONSUMED),
    STATE_CONFLICT(409, HttpStatus.OK.value(), "评论状态已变化，请刷新后重试", CommentConstants.REASON_STATE_CONFLICT),

    // -------- 资源可用性与审核类（HTTP 200，业务码 400 / 404 / 409） --------
    POST_UNAVAILABLE(400, HttpStatus.OK.value(), "操作失败，请刷新后重试", CommentConstants.REASON_POST_UNAVAILABLE),
    COMMENT_UNAVAILABLE(400, HttpStatus.OK.value(), "操作失败，请刷新后重试", CommentConstants.REASON_COMMENT_UNAVAILABLE),
    PARENT_UNAVAILABLE(400, HttpStatus.OK.value(), "操作失败，请刷新后重试", CommentConstants.REASON_PARENT_UNAVAILABLE),
    COMMENTS_DISABLED(400, HttpStatus.OK.value(), "评论发布已关闭", CommentConstants.REASON_COMMENTS_DISABLED),
    ANONYMOUS_DISABLED(400, HttpStatus.OK.value(), "操作失败，请刷新后重试", CommentConstants.REASON_ANONYMOUS_DISABLED),
    CONTENT_REJECTED(400, HttpStatus.OK.value(), "内容未通过安全检测，请修改后重试", CommentConstants.REASON_CONTENT_REJECTED),
    AUDIT_TIMEOUT(400, HttpStatus.OK.value(), "内容审核超时，请稍后重试", CommentConstants.REASON_AUDIT_TIMEOUT),

    // -------- 下游与系统异常类（HTTP 500，业务码 500） --------
    RESULT_UNKNOWN(500, HttpStatus.INTERNAL_SERVER_ERROR.value(), CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE, CommentConstants.REASON_RESULT_UNKNOWN),
    CONFIGURATION_UNAVAILABLE(500, HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务暂时不可用，请稍后重试", CommentConstants.REASON_CONFIGURATION_UNAVAILABLE),
    INTERNAL_ERROR(500, HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务暂时不可用，请稍后重试", CommentConstants.REASON_INTERNAL_ERROR),
    IDENTITY_UNAVAILABLE(500, HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务暂时不可用，请稍后重试", CommentConstants.REASON_IDENTITY_UNAVAILABLE),
    PROFILE_UNAVAILABLE(500, HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务暂时不可用，请稍后重试", CommentConstants.REASON_PROFILE_UNAVAILABLE),
    AUDIT_UNAVAILABLE(500, HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务暂时不可用，请稍后重试", CommentConstants.REASON_AUDIT_UNAVAILABLE),
    RATE_LIMIT_UNAVAILABLE(500, HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务暂时不可用，请稍后重试", CommentConstants.REASON_RATE_LIMIT_UNAVAILABLE);

    private static final Map<String, CommentErrorCode> BY_REASON;

    static {
        Map<String, CommentErrorCode> index = new HashMap<>(values().length * 2);
        for (CommentErrorCode code : values()) {
            index.put(code.reason, code);
        }
        BY_REASON = Collections.unmodifiableMap(index);
    }

    private final int code;
    private final int httpStatus;
    private final String message;
    private final String reason;

    /**
     * 按稳定 reason 码反查对应错误枚举（未知时返回 {@code null}）。
     */
    public static CommentErrorCode fromReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        return BY_REASON.get(reason);
    }

    /**
     * 构造标准评论业务异常。
     */
    public BusinessException toException() {
        return new BusinessException(this);
    }

    /**
     * 构造携带根因异常的评论业务异常（堆栈仅记服务端日志，不暴露给客户端）。
     */
    public BusinessException toException(Throwable cause) {
        return new BusinessException(this, this.message, this.reason, cause);
    }

    /**
     * 构造携带退避重试毫秒数的限流异常。
     */
    public static BusinessException rateLimited(long retryAfterMs) {
        long clamped = Math.min(Math.max(retryAfterMs, 0L), Integer.MAX_VALUE);
        return new BusinessException(
                RATE_LIMITED.httpStatus,
                RATE_LIMITED.code,
                RATE_LIMITED.message,
                RATE_LIMITED.reason,
                clamped,
                null
        );
    }

    /**
     * 按操作上下文解析最终对外 HTTP 状态码、业务码与精确提示文案。
     */
    public ResolvedError resolveFor(CommentOperationType operation, Long retryAfterMs) {
        HttpStatus status = HttpStatus.resolve(this.httpStatus);
        if (status == null) {
            status = HttpStatus.OK;
        }
        int resolvedCode = this.code;
        String resolvedMessage = this.message;

        if (this == POST_UNAVAILABLE && operation != null && operation.isPostUnavailableConflict()) {
            resolvedCode = 409;
            resolvedMessage = "帖子已不可操作，请刷新后重试";
        } else if (this == COMMENT_UNAVAILABLE && operation != null) {
            if (operation.isCommentUnavailableConflict()) {
                resolvedCode = 409;
                resolvedMessage = "评论已不可操作，请刷新后重试";
            } else if (operation.isCommentUnavailableNotFound()) {
                resolvedCode = 404;
                resolvedMessage = "评论不存在";
            }
        } else if (this == CONTENT_REJECTED && operation != null && operation.isContentRejectedConsumesOpportunity()) {
            resolvedMessage = "内容未通过安全检测，本帖评论机会已使用";
        } else if (this == RESULT_UNKNOWN && operation != null) {
            resolvedMessage = operation.getResultUnknownMessage();
        }

        Integer clampedRetry = retryAfterMs != null
                ? (int) Math.min(Math.max(retryAfterMs, 0L), Integer.MAX_VALUE)
                : null;
        return new ResolvedError(status, resolvedCode, resolvedMessage, this.reason, clampedRetry);
    }

    /**
     * 映射后的对外错误解析结果。
     */
    public record ResolvedError(
            HttpStatus httpStatus,
            int code,
            String message,
            String reason,
            Integer retryAfterMs
    ) {
    }
}
