package com.echofeed.gateway.enums;

import io.github.kuebyte.base.core.exception.IErrorCode;
import com.echofeed.gateway.constant.CommunityConstants;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 网关统一业务错误码枚举（实现 {@link IErrorCode}，完整保留前端契约所需的 status/code/reason 语义）。
 */
@Getter
@RequiredArgsConstructor
public enum GatewayErrorCode implements IErrorCode {

    /**
     * 参数格式或业务边界校验失败
     */
    INVALID_PARAMS(CommunityConstants.CODE_BAD_REQUEST, CommunityConstants.CODE_BAD_REQUEST, "参数错误：请求参数格式非法", "invalid_params"),

    /**
     * 登录态缺失或鉴权失败（网关标准信封 status=401, code=101）
     */
    UNLOGIN(CommunityConstants.CODE_UNLOGIN, CommunityConstants.CODE_UNAUTHORIZED, "认证失败", "unauthorized"),

    /**
     * 未授权访问（标准 401 业务码）
     */
    UNAUTHORIZED(CommunityConstants.CODE_UNAUTHORIZED, CommunityConstants.CODE_BAD_REQUEST, "未授权", "unauthorized"),

    /**
     * 无操作权限
     */
    FORBIDDEN(CommunityConstants.CODE_FORBIDDEN, CommunityConstants.CODE_BAD_REQUEST, "暂无操作权限", "forbidden"),

    /**
     * 身份服务暂不可用
     */
    IDENTITY_UNAVAILABLE(CommunityConstants.CODE_INTERNAL_ERROR, CommunityConstants.CODE_INTERNAL_ERROR, "身份服务不可用", "identity_unavailable"),

    /**
     * 帖子不存在
     */
    POST_NOT_FOUND(CommunityConstants.CODE_NOT_FOUND, CommunityConstants.CODE_BAD_REQUEST, "帖子不存在", ""),

    /**
     * 帖子已下架
     */
    POST_OFFLINE(CommunityConstants.CODE_GONE, CommunityConstants.CODE_BAD_REQUEST, "帖子已下架", ""),

    /**
     * 精选帖子已下架或不存在
     */
    POST_REMOVED(CommunityConstants.CODE_GONE, CommunityConstants.CODE_BAD_REQUEST, "帖子已下架或不存在", CommunityConstants.REASON_POST_REMOVED),

    /**
     * 点赞操作过于频繁
     */
    TOO_MANY_LIKES(CommunityConstants.CODE_TOO_MANY_LIKES, CommunityConstants.CODE_BAD_REQUEST, "操作过于频繁，请稍后再试", CommunityConstants.REASON_LIKE_RATE_LIMIT),

    /**
     * 频道白名单门禁拦截
     */
    WHITELIST_BLOCKED(CommunityConstants.CODE_LOCKED, CommunityConstants.CODE_LOCKED, "当前空间暂未开放该频道", "whitelist_blocked"),

    /**
     * 频道开放时段门禁拦截
     */
    TIME_LOCKED(CommunityConstants.CODE_FORBIDDEN, CommunityConstants.CODE_FORBIDDEN, "当前时段暂未开放浏览", "time_locked"),

    /**
     * 频道每日浏览时长超限拦截
     */
    DURATION_EXCEEDED(CommunityConstants.CODE_RATE_LIMITED, CommunityConstants.CODE_RATE_LIMITED, "今日浏览时长已达上限", "duration_exceeded"),

    /**
     * 频道评论开关关闭拦截
     */
    COMMENTS_DISABLED(CommunityConstants.CODE_FORBIDDEN, CommunityConstants.CODE_FORBIDDEN, "评论功能暂未开放", "comments_disabled"),

    /**
     * Redis 依赖不可用
     */
    REDIS_UNAVAILABLE(CommunityConstants.CODE_SERVICE_UNAVAILABLE, CommunityConstants.CODE_BAD_REQUEST, "Redis 服务暂不可用", "redis_unavailable"),

    /**
     * 下游微服务暂不可用
     */
    UPSTREAM_UNAVAILABLE(CommunityConstants.CODE_SERVICE_UNAVAILABLE, CommunityConstants.CODE_BAD_REQUEST, "下游服务暂不可用", "upstream_unavailable"),

    /**
     * 网关内部未预期异常
     */
    INTERNAL_ERROR(CommunityConstants.CODE_INTERNAL_ERROR, CommunityConstants.CODE_BAD_REQUEST, "服务内部异常", "internal_error");

    private final int code;

    /**
     * 网关信封内 {@code status} 字段值（网关业务错误信封 HTTP 状态码统一 200，由信封内 status/code 区分）
     */
    private final int envelopeStatus;

    private final String message;
    private final String reason;

    @Override
    public int getHttpStatus() {
        return 200;
    }
}
