package com.echofeed.post.interceptor;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明接口需要已登录用户认证（由 {@link PostAuthInterceptor} 统一验签并写入 {@code UserContextHolder}）。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireUser {

    /**
     * 是否优先调用 account-service 实时验签（默认 {@code true}，5xx 不可达时自动降级本地 JWT 验签）。
     */
    boolean verifyRemote() default true;
}
