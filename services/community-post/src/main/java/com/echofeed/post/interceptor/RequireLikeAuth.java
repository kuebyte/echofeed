package com.echofeed.post.interceptor;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明 C 端点赞/取消点赞/点赞状态接口鉴权策略（安全收紧）：
 * 仅信任经过验签的 JWT 或经过内部服务凭证核验的网关透传 {@code X-User-Id}，严禁信任裸 {@code X-User-Id} 或请求体 {@code user_id}。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireLikeAuth {
}
