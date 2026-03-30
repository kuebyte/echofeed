package com.echofeed.pool.mq.handler;

import com.echofeed.pool.mq.dto.PostChangeEvent;

import java.util.Set;

/**
 * 帖子变更事件分类处理策略接口。
 * <p>
 * 由 Spring 自动注入全部 5 个策略实现（发布/下架/更新/删除/置顶点赞），按 {@code event_type} 清晰路由分发。
 */
public interface PostEventHandler {

    /**
     * 返回当前策略处理器负责的事件类型集合（如 {@code create}/{@code publish}）。
     */
    Set<String> supportedEventTypes();

    /**
     * 执行单条帖子变更事件处理（PG 事务落库在前，Redis 索引更新在事务提交之后）。
     */
    void handle(PostChangeEvent event, PostEventContext context);
}
