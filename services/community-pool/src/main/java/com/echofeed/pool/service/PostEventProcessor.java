package com.echofeed.pool.service;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.PostMetadataLoader.DiscoverMetadataBundle;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import com.echofeed.pool.mq.handler.PostEventBatchPlanner;
import com.echofeed.pool.mq.handler.PostEventBatchPlanner.LightweightPair;
import com.echofeed.pool.mq.handler.PostEventBatchPlanner.PlannedPostBatch;
import com.echofeed.pool.mq.handler.PostEventContext;
import com.echofeed.pool.mq.handler.PostEventHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Kafka {@code community.post.events} 帖子变更批处理编排器。
 * <p>
 * 通过 {@link PostEventBatchPlanner} 完成批内塌缩/保序规划，经 {@link PostMetadataLoader} 无休眠预加载主发现流元数据，
 * 再将每条事件按 {@code event_type} 清晰路由至 5 个聚焦策略处理器（发布/下架/更新/删除/置顶点赞）。
 * 任何不可跳过的存储层失败均向上抛异常，由 Spring Kafka 指数退避重试 5 次后自动转入 {@code *.DLT} 死信队列。
 */
@Slf4j
@Service
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
public class PostEventProcessor {

    private final PostEventBatchPlanner batchPlanner;
    private final PostMetadataLoader postMetadataLoader;
    private final Map<String, PostEventHandler> handlerRegistry;
    private final PoolMetrics metrics;

    public PostEventProcessor(
            PostEventBatchPlanner batchPlanner,
            PostMetadataLoader postMetadataLoader,
            List<PostEventHandler> handlers,
            PoolMetrics metrics
    ) {
        this.batchPlanner = batchPlanner;
        this.postMetadataLoader = postMetadataLoader;
        this.metrics = metrics;
        Map<String, PostEventHandler> map = new LinkedHashMap<>();
        if (handlers != null) {
            for (PostEventHandler handler : handlers) {
                if (handler == null || handler.supportedEventTypes() == null) {
                    continue;
                }
                for (String eventType : handler.supportedEventTypes()) {
                    map.put(eventType, handler);
                }
            }
        }
        this.handlerRegistry = Collections.unmodifiableMap(map);
    }

    /**
     * 处理一批已完成强类型反序列化的帖子生命周期与轻量变更事件。
     */
    public void processEvents(List<PostChangeEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }

        PlannedPostBatch planned = batchPlanner.plan(events, metrics);
        if (planned.uniquePostIds.isEmpty()) {
            return;
        }

        DiscoverMetadataBundle discoverBatch = null;
        RuntimeException discoverBatchErr = null;
        List<Long> discoverIds = batchPlanner.collectDiscoverBatchPostIds(planned);
        if (!discoverIds.isEmpty()) {
            try {
                discoverBatch = postMetadataLoader.loadDiscoverBatchForEvents(discoverIds);
            } catch (RuntimeException ex) {
                discoverBatchErr = ex;
                log.error("[pool-event] 批量回查主发现流帖子数据失败: ids={}, err={}", discoverIds, ex.getMessage());
            }
        }

        PostEventContext context = new PostEventContext(discoverBatch, discoverBatchErr);
        for (Long pid : planned.uniquePostIds) {
            List<PostChangeEvent> orderedSeq = planned.ordered.get(pid);
            if (orderedSeq != null) {
                for (PostChangeEvent evt : orderedSeq) {
                    dispatchEvent(evt, context);
                }
            } else {
                PostChangeEvent lifecycleEvt = planned.lifecycle.get(pid);
                if (lifecycleEvt != null) {
                    dispatchEvent(lifecycleEvt, context);
                }
            }

            LightweightPair lightEvents = planned.lightweight.get(pid);
            if (lightEvents != null) {
                PostChangeEvent terminal = planned.terminalLifecycle(pid);
                boolean deleted = terminal != null && PoolConstants.POST_EVENT_DELETE.equals(terminal.getEventType());
                if (deleted) {
                    log.debug("[pool-event] 帖子在本批次已被删除，跳过轻量更新防复活: postId={}", pid);
                } else {
                    for (PostChangeEvent lightEvt : lightEvents.ordered()) {
                        dispatchEvent(lightEvt, context);
                    }
                }
            }
        }

        if (context.hasFailure()) {
            throw new IllegalStateException(
                    "event consumer: batch had failures (db=" + context.isDbFailed()
                            + ", redis=" + context.isRedisFailed() + "), offset not committed"
            );
        }
        log.debug("[pool-event] 批次处理完成: raw={}, dedupPosts={}, skipAudience={}",
                events.size(), planned.uniquePostIds.size(), context.getSkipAudience());
    }

    private void dispatchEvent(PostChangeEvent event, PostEventContext context) {
        PostEventHandler handler = handlerRegistry.get(event.getEventType());
        if (handler == null) {
            if (metrics != null) {
                metrics.recordPostEventDrop("unhandled_event_type", event.getEventType());
            }
            log.warn("[pool-event] 未找到对应事件策略处理器: postId={}, eventType={}",
                    event.postIdValue(), event.getEventType());
            return;
        }
        handler.handle(event, context);
    }
}
