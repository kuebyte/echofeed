package com.echofeed.post.comment.interceptor;

import com.echofeed.post.comment.enums.CommentOperationType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * C 端评论与站内互动提醒接口鉴权与严格查询参数白名单声明注解。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface CommentUserAuth {

    /**
     * 当前端点对应的评论操作类型（决定指标标签、精选准入与错误文案）。
     */
    CommentOperationType operation();

    /**
     * 除 {@code scene} 之外允许出现的查询参数名白名单。
     */
    String[] allowedQueryParams() default {};
}
