package com.echofeed.gateway.exception;

import io.github.kuebyte.base.core.exception.BusinessException;
import lombok.Getter;

/**
 * 评论、互动提醒与贡献榜上游代理异常（继承 {@link BusinessException}，严格保留混合 HTTP 状态码与操作级提示文案）。
 */
@Getter
public class CommentGatewayException extends BusinessException {

    public static final String DEFAULT_RESULT_UNKNOWN_MESSAGE = "请求结果待确认，请刷新相关列表或状态";

    /**
     * 可选操作级自定义提示文案（例如发评与全部已读的 result_unknown 场景化文案）
     */
    private final String detailMessage;

    public CommentGatewayException(int httpStatus, int code, String reason, String message) {
        this(httpStatus, code, reason, message, null, null);
    }

    public CommentGatewayException(
            int httpStatus,
            int code,
            String reason,
            String message,
            String detailMessage,
            Integer retryAfterMs
    ) {
        super(httpStatus, code, message, reason, retryAfterMs != null ? retryAfterMs.longValue() : null, null);
        this.detailMessage = detailMessage;
    }

    public static CommentGatewayException ofReason(String reason) {
        return ofReason(reason, null);
    }

    public static CommentGatewayException ofReason(String reason, String detailMessage) {
        String resolved = (reason != null && !reason.isBlank()) ? reason.trim() : "internal_error";
        return switch (resolved) {
            case "unauthenticated" -> new CommentGatewayException(401, 401, resolved, "认证或权限校验未通过");
            case "permission_denied", "scene_disabled" ->
                    new CommentGatewayException(403, 403, resolved, "暂无操作权限");
            case "request_too_large" ->
                    new CommentGatewayException(200, 413, resolved, "请求内容过大");
            case "result_unknown" -> new CommentGatewayException(
                    500,
                    500,
                    resolved,
                    (detailMessage != null && !detailMessage.isBlank()) ? detailMessage : DEFAULT_RESULT_UNKNOWN_MESSAGE,
                    detailMessage,
                    null
            );
            case "identity_unavailable" ->
                    new CommentGatewayException(500, 500, resolved, "身份服务暂时不可用，请稍后重试");
            case "configuration_unavailable", "upstream_unavailable" ->
                    new CommentGatewayException(500, 500, resolved, "服务暂时不可用");
            case "opportunity_consumed" ->
                    new CommentGatewayException(200, 409, resolved, "你已经参与过该帖评论");
            case "state_conflict" ->
                    new CommentGatewayException(200, 409, resolved, "评论状态已变化，请刷新后重试");
            case "invalid_argument", "invalid_scene" ->
                    new CommentGatewayException(200, 400, resolved, "请求参数不正确");
            default -> new CommentGatewayException(500, 500, "internal_error", "服务暂时不可用");
        };
    }

    public static CommentGatewayException requestTooLarge() {
        return ofReason("request_too_large");
    }

    public static CommentGatewayException upstreamUnavailable() {
        return ofReason("upstream_unavailable");
    }

    public static CommentGatewayException resultUnknown(String detailMessage) {
        return ofReason("result_unknown", detailMessage);
    }
}
