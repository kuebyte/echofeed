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
 * 策略处理器 2：帖子下架事件（{@code unpublish}）。
 * <p>
 * 负责将下架帖子从目标频道倒排索引移除并将正排状态置为 {@code offline}（PG 事务落库后再写 Redis）。
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
@RequiredArgsConstructor
public class PostUnpublishEventHandler implements PostEventHandler {

    private static final Set<String> SUPPORTED = Set.of(PoolConstants.POST_EVENT_UNPUBLISH);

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
            log.error("[pool-event] 下架事件解析目标频道失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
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
                    syncSupport.syncFeaturedPost(event, PoolRedisKeys.FEATURED_INVERTED_INDEX, true);
                } catch (StorageException ex) {
                    context.markStorageFailure(ex);
                    log.error("[pool-event] featured 下架同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } catch (Exception ex) {
                    context.markDbFailed();
                    log.error("[pool-event] featured 下架同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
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
                    log.error("[pool-event] discover 下架同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } catch (Exception ex) {
                    context.markDbFailed();
                    log.error("[pool-event] discover 下架同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                }
            } else {
                context.incrementSkipAudience();
                log.warn("[pool-event] 下架事件跳过未知受众值: postId={}, audience={}", event.postIdValue(), audience);
            }
        }
    }
}
