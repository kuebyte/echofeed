package com.echofeed.pool.mq.handler;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import com.echofeed.pool.mq.handler.PostEventContext.StorageException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * 策略处理器 1：帖子创建与发布事件（{@code create} / {@code publish}）。
 * <p>
 * 负责将新发布帖子按目标投放频道（discover / featured）先落库 PG 事务，再更新 Redis 倒排与正排索引。
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
@RequiredArgsConstructor
public class PostPublishEventHandler implements PostEventHandler {

    private static final Set<String> SUPPORTED = Set.of(
            PoolConstants.POST_EVENT_CREATE,
            PoolConstants.POST_EVENT_PUBLISH
    );

    private final PostRedisIndexSyncSupport syncSupport;
    private final PoolMetrics metrics;

    @Override
    public Set<String> supportedEventTypes() {
        return SUPPORTED;
    }

    @Override
    public void handle(PostChangeEvent event, PostEventContext context) {
        List<Integer> audiences;
        try {
            audiences = syncSupport.resolveTargetAudiences(event, context);
        } catch (Exception ex) {
            context.markDbFailed();
            log.error("[pool-event] 发布事件解析目标频道失败: postId={}, eventType={}, err={}",
                    event.postIdValue(), event.getEventType(), ex.getMessage());
            return;
        }
        if (audiences.isEmpty()) {
            context.incrementSkipAudience();
            metrics.recordPostEventDrop("empty_audience", event.getEventType());
            return;
        }

        for (int audience : audiences) {
            if (audience == PoolConstants.TARGET_AUDIENCE_FEATURED) {
                try {
                    syncSupport.syncFeaturedPost(event, PoolRedisKeys.FEATURED_INVERTED_INDEX, false);
                } catch (StorageException ex) {
                    context.markStorageFailure(ex);
                    log.error("[pool-event] featured 发布同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } catch (Exception ex) {
                    context.markDbFailed();
                    log.error("[pool-event] featured 发布同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                }
            } else if (audience == PoolConstants.TARGET_AUDIENCE_DISCOVER) {
                if (context.getDiscoverBatchErr() != null) {
                    context.markDbFailed();
                    continue;
                }
                try {
                    syncSupport.syncDiscoverPost(event, PoolRedisKeys.DISCOVER_INVERTED_INDEX, context);
                } catch (StorageException ex) {
                    context.markStorageFailure(ex);
                    log.error("[pool-event] discover 发布同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } catch (Exception ex) {
                    context.markDbFailed();
                    log.error("[pool-event] discover 发布同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                }
            } else {
                context.incrementSkipAudience();
                log.warn("[pool-event] 发布事件跳过未知受众值: postId={}, audience={}", event.postIdValue(), audience);
            }
        }
    }
}
