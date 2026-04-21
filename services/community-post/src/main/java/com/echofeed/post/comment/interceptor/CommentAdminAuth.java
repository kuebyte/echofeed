package com.echofeed.post.comment.interceptor;

import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.enums.CommentScene;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 管理端评论治理接口鉴权与场景路由声明注解。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface CommentAdminAuth {

    /**
     * 当前管理端点对应的操作类型与权限位。
     */
    CommentOperationType operation();

    /**
     * 固定场景（仅在 {@code postScoped == false} 时生效）。
     */
    CommentScene scene() default CommentScene.DISCOVER;

    /**
     * 是否为帖子级接口（允许通过查询参数 {@code scene} 切换场景，默认仅主发现流）。
     */
    boolean postScoped() default false;

    /**
     * 允许出现的查询参数名白名单（{@code postScoped == true} 时自动放行 {@code scene}）。
     */
    String[] allowedQueryParams() default {};
}
