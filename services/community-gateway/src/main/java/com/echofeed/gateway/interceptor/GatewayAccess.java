package com.echofeed.gateway.interceptor;

import com.echofeed.gateway.enums.AuthMode;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明网关路由的鉴权模式、频道准入门禁与频道评论开关门禁。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface GatewayAccess {

    /**
     * 路由鉴权模式
     */
    AuthMode auth() default AuthMode.REQUIRED;

    /**
     * 是否经过频道准入门禁（{@link ChannelAdmissionInterceptor}）
     */
    boolean admission() default true;

    /**
     * 是否经过频道评论开关门禁（{@link ChannelCommentGateInterceptor}；本人删评与互动提醒须设为 {@code false}）
     */
    boolean commentGate() default false;
}
