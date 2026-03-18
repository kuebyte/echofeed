package com.echofeed.collector.manager;

import io.github.kuebyte.base.security.context.UserContext;

/**
 * 访问令牌验签管理器接口，支持本地 HS256 无状态验签与基于 OpenFeign 的远端用户中心实时核验。
 */
@FunctionalInterface
public interface TokenVerifier {

    /**
     * 校验 {@code Authorization} 请求头或纯 JWT 文本并返回不可变 {@link UserContext}；校验失败时抛出异常。
     *
     * @param rawAuthHeader 原始 Authorization 请求头值或纯 JWT 文本
     * @return 已认证的不可变用户上下文
     */
    UserContext verify(String rawAuthHeader);
}
