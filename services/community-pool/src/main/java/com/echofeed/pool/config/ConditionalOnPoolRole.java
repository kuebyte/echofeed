package com.echofeed.pool.config;

import org.springframework.context.annotation.Conditional;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 按内容池运行角色条件装配 Bean（对应 Spring Profile：{@code all} / {@code api} / {@code event-consumer} / {@code report-consumer}）。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(PoolRoleCondition.class)
public @interface ConditionalOnPoolRole {

    /**
     * 满足列表中的任意一个角色即启用该 Bean。
     */
    PoolRole[] value();

    /**
     * 内容池服务可独立启停的三大职责角色。
     */
    enum PoolRole {
        /** HTTP 内部查询与恢复接口 */
        API,
        /** community.post.events 帖子变更消费者 */
        EVENT_CONSUMER,
        /** community.track.events 埋点统计消费者 */
        REPORT_CONSUMER
    }
}
