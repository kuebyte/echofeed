package com.echofeed.collector.enums;

import io.github.kuebyte.base.core.exception.IErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * event-collector 对外埋点上报错误码枚举，实现统一 {@link IErrorCode} 契约。
 */
@Getter
@RequiredArgsConstructor
public enum CollectorErrorCode implements IErrorCode {

    /**
     * 请求成功
     */
    OK(0, 200, "SUCCESS", ""),

    /**
     * 请求参数错误（空请求体、非法 JSON、批量格式错误；沿用对外埋点 HTTP 200 + body.status=400 兼容契约）
     */
    ERR_REQUEST(100400, 200, "请求参数错误", "invalid_params"),

    /**
     * 请求体超出单次最大字节限制（显式返回 HTTP 413）
     */
    ERR_PAYLOAD_TOO_LARGE(100400, 413, "请求参数错误", "payload_too_large"),

    /**
     * 请求被拒绝
     */
    ERR_FORBIDDEN(100403, 403, "请求被拒绝", "forbidden"),

    /**
     * 未找到资源
     */
    ERR_NOT_FOUND(100404, 404, "没有找到", "not_found"),

    /**
     * 无权限
     */
    ERR_NO_PERMISSION(100405, 403, "无权限", "no_permission"),

    /**
     * 认证失败（非法 JWT 被拒绝、禁用匿名且缺少 Token）
     */
    ERR_AUTH_FAIL(100406, 401, "认证失败", "unauthorized"),

    /**
     * 触发分钟级频控限流（显式返回 HTTP 429）
     */
    ERR_RATE_LIMITED(100429, 429, "请求过于频繁，请稍后重试", "rate_limited"),

    /**
     * 服务器内部错误（严格返回真实 HTTP 500）
     */
    ERR_SERVER(100500, 500, "服务器错误", "internal_error"),

    /**
     * 存储信息失败
     */
    ERR_UPDATE(100502, 502, "存储信息失败", "storage_error");

    private final int code;
    private final int httpStatus;
    private final String message;
    private final String reason;
}
