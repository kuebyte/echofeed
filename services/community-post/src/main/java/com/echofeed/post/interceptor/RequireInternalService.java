package com.echofeed.post.interceptor;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明内部服务间调用接口，校验 {@code X-Internal-Token} 或 {@code X-Service-Name/Token}（支持配置自定义服务头名）。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireInternalService {
}
