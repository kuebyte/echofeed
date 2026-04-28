package com.echofeed.gateway.exception;

import io.github.kuebyte.base.core.exception.BusinessException;
import lombok.Getter;

/**
 * 投稿线索提交业务与确认态异常（基于白名单契约输出错误信息，严禁透出未受信任的上游原文）。
 */
@Getter
public class ClueBusinessException extends BusinessException {

    private final int rawCode;
    private final String rawReason;

    public ClueBusinessException(int code, String reason) {
        super(200, code, reason != null ? reason : "result_unknown", reason != null ? reason : "result_unknown");
        this.rawCode = code;
        this.rawReason = reason != null ? reason : "result_unknown";
    }

    /**
     * 将下游错误映射为严格受控的对外状态码、reason 与提示语，无法确认落库结果时一律返回 result_unknown。
     */
    public PublicClueError toPublicError() {
        int expectedCode = clueReasonCode(rawReason);
        int resolvedCode = (expectedCode == 0 || expectedCode != rawCode) ? 500 : expectedCode;
        String resolvedReason = (expectedCode == 0 || expectedCode != rawCode) ? "result_unknown" : rawReason;
        String message = "请求被拒绝，请检查原提交参数";
        if ("result_unknown".equals(resolvedReason)) {
            message = "结果待确认，请保留原提交参数，不要据此重新发起提交";
        } else if (resolvedCode >= 500) {
            message = "服务暂不可用，请稍后重试";
        }
        return new PublicClueError(resolvedCode, resolvedReason, message);
    }

    public static int clueReasonCode(String reason) {
        if (reason == null) {
            return 0;
        }
        return switch (reason) {
            case "invalid_argument", "invalid_content", "anonymous_disabled" -> 400;
            case "permission_denied", "scene_disabled" -> 403;
            case "idempotency_conflict" -> 409;
            case "rate_limited", "busy_retry_later" -> 429;
            case "configuration_unavailable", "identity_unavailable", "profile_unavailable",
                 "audit_unavailable", "rate_limit_unavailable" -> 503;
            case "result_unknown" -> 500;
            default -> 0;
        };
    }

    public record PublicClueError(int code, String reason, String message) {
    }
}
