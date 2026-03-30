package com.echofeed.pool.mq.handler;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.PostMetadataLoader.DiscoverMetadataBundle;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import com.echofeed.pool.mq.handler.PostEventContext.StorageException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * 策略处理器 4：帖子删除事件（{@code delete}）。
 * <p>
 * 负责按频道先在 PG 事务内清理倒排及轻量排序表记录，提交后再删除 Redis 倒排成员与正排 Hash；
 * 主发现流若在主库核验发现帖子并未删除（乱序重放保护），则按主库最新状态对账回写。
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
@RequiredArgsConstructor
public class PostDeleteEventHandler implements PostEventHandler {

    private static final Set<String> SUPPORTED = Set.of(PoolConstants.POST_EVENT_DELETE);

    private final PostRedisIndexSyncSupport syncSupport;
    private final PostMetadataLoader postMetadataLoader;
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
            log.error("[pool-event] 删除事件解析目标频道失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
            return;
        }
        if (audiences.isEmpty()) {
            context.incrementSkipAudience();
            metrics.recordPostEventDrop("empty_audience", event.getEventType());
            return;
        }

        for (int audience : audiences) {
            if (audience == PoolConstants.TARGET_AUDIENCE_FEATURED) {
                boolean success = false;
                try {
                    syncSupport.deleteFeaturedPost(PoolRedisKeys.FEATURED_INVERTED_INDEX, event.postIdValue());
                    success = true;
                } catch (StorageException ex) {
                    context.markStorageFailure(ex);
                    log.error("[pool-event] featured 删除同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } catch (Exception ex) {
                    context.markDbFailed();
                    log.error("[pool-event] featured 删除同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } finally {
                    metrics.recordPostEvent(PoolConstants.SCENE_FEATURED, event.getEventType(), success);
                }
            } else if (audience == PoolConstants.TARGET_AUDIENCE_DISCOVER) {
                boolean success = false;
                try {
                    handleDiscoverDelete(event, context);
                    success = true;
                } catch (StorageException ex) {
                    context.markStorageFailure(ex);
                    log.error("[pool-event] discover 删除同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } catch (Exception ex) {
                    context.markDbFailed();
                    log.error("[pool-event] discover 删除同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } finally {
                    metrics.recordPostEvent(PoolConstants.SCENE_DISCOVER, event.getEventType(), success);
                }
            } else {
                context.incrementSkipAudience();
                log.warn("[pool-event] 删除事件跳过未知受众值: postId={}, audience={}", event.postIdValue(), audience);
            }
        }
    }

    private void handleDiscoverDelete(PostChangeEvent evt, PostEventContext context) {
        long postId = evt.postIdValue();
        DiscoverMetadataBundle batch = context.getDiscoverBatch();
        PostEntity loaded = (batch != null)
                ? batch.posts().get(postId)
                : postMetadataLoader.loadSinglePostOnceWithRetry(postId);
        if (loaded == null || Boolean.TRUE.equals(loaded.getIsDeleted())) {
            syncSupport.deleteDiscoverPost(PoolRedisKeys.DISCOVER_INVERTED_INDEX, postId);
            return;
        }
        syncSupport.syncDiscoverLoadedPost(
                evt,
                PoolRedisKeys.DISCOVER_INVERTED_INDEX,
                loaded,
                batch != null ? batch.tagsByPostId() : postMetadataLoader.loadTagsByPostIds(List.of(postId)),
                batch != null ? batch.statsByPostId() : postMetadataLoader.loadStatsByPostIds(List.of(postId)),
                batch != null ? batch.activePinsByPostId()
                        : postMetadataLoader.loadActivePinsMap(PoolConstants.SCENE_DISCOVER, Instant.now().getEpochSecond())
        );
    }
}
