package com.echofeed.gateway.exception;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.vo.AdmissionBlockedVO;
import lombok.Getter;

/**
 * 网关准入与鉴权拦截异常（继承 {@link BusinessException}，可携带结构化门禁提示载荷），
 * 由各 {@code HandlerInterceptor} 抛出并统一交由 {@link GatewayExceptionHandler} 渲染响应。
 */
@Getter
public class GatewayAccessDeniedException extends BusinessException {

    /**
     * 信封内 {@code status} 字段值（例如 401/403/423/429/500）
     */
    private final int envelopeStatus;

    /**
     * 可选附加门禁载荷（如时段门禁 next_open_at、时长门禁 accumulated_seconds 等）
     */
    private final AdmissionBlockedVO admissionData;

    /**
     * 记录拦截时刻的 Unix 秒级时间戳（便于测试时钟可控）
     */
    private final Long serverTime;

    public GatewayAccessDeniedException(
            GatewayErrorCode errorCode,
            String message,
            AdmissionBlockedVO admissionData,
            Long serverTime
    ) {
        super(errorCode, message);
        this.envelopeStatus = errorCode.getEnvelopeStatus();
        this.admissionData = admissionData;
        this.serverTime = serverTime;
    }

    public static GatewayAccessDeniedException unlogin(String message) {
        return new GatewayAccessDeniedException(GatewayErrorCode.UNLOGIN, message, null, null);
    }

    public static GatewayAccessDeniedException invalidSpaceHeader() {
        return new GatewayAccessDeniedException(GatewayErrorCode.INVALID_PARAMS, "X-Space-Id 格式错误", null, null);
    }

    public static GatewayAccessDeniedException identityUnavailable() {
        return new GatewayAccessDeniedException(GatewayErrorCode.IDENTITY_UNAVAILABLE, "身份服务不可用", null, null);
    }

    public static GatewayAccessDeniedException whitelistBlocked(String message, long serverTime) {
        AdmissionBlockedVO data = AdmissionBlockedVO.builder()
                .majorMessage(message)
                .build();
        return new GatewayAccessDeniedException(GatewayErrorCode.WHITELIST_BLOCKED, message, data, serverTime);
    }

    public static GatewayAccessDeniedException timeLocked(
            String message,
            String minorMessage,
            String nextOpenAt,
            long serverTime
    ) {
        AdmissionBlockedVO data = AdmissionBlockedVO.builder()
                .nextOpenAt(nextOpenAt)
                .majorMessage(message)
                .minorMessage(minorMessage)
                .build();
        return new GatewayAccessDeniedException(GatewayErrorCode.TIME_LOCKED, message, data, serverTime);
    }

    public static GatewayAccessDeniedException durationExceeded(
            String message,
            String minorMessage,
            int thresholdMinutes,
            int accumulatedSeconds,
            int thresholdSeconds,
            long lastUpdatedAt,
            long serverTime
    ) {
        AdmissionBlockedVO data = AdmissionBlockedVO.builder()
                .thresholdMinutes(thresholdMinutes)
                .majorMessage(message)
                .minorMessage(minorMessage)
                .accumulatedSeconds(accumulatedSeconds)
                .thresholdSeconds(thresholdSeconds)
                .allowed(false)
                .lastUpdatedAt(lastUpdatedAt)
                .build();
        return new GatewayAccessDeniedException(GatewayErrorCode.DURATION_EXCEEDED, message, data, serverTime);
    }

    public static GatewayAccessDeniedException commentsDisabled() {
        return new GatewayAccessDeniedException(GatewayErrorCode.COMMENTS_DISABLED, "评论功能暂未开放", null, null);
    }
}
