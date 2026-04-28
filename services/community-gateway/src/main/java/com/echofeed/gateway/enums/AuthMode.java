package com.echofeed.gateway.enums;

/**
 * 网关路由鉴权模式枚举。
 */
public enum AuthMode {

    /**
     * 无需鉴权（如 /healthz 探针）
     */
    NONE,

    /**
     * 公开可读接口：支持游客免登浏览（未带 Token 以匿名放行，携带 Token 则强制验签）
     */
    OPTIONAL,

    /**
     * 登录态强制鉴权：必须携带合法 Bearer Token
     */
    REQUIRED,

    /**
     * 评论与互动提醒专用严格鉴权（输出 CommentResponse 兼容信封）
     */
    COMMENT
}
