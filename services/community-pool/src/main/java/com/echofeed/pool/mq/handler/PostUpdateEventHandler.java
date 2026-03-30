package com.echofeed.pool.mq.handler;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.entity.PostStatisticsEntity;
import com.echofeed.pool.entity.TagEntity;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.PostMetadataLoader.DiscoverMetadataBundle;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import com.echofeed.pool.mq.handler.PostEventContext.StorageException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 策略处理器 3：帖子内容更新与受众频道迁移事件（{@code update} / {@code audience_exchange}）。
 * <p>
 * 涉及主发现流的受众迁移以主库快照为唯一真相源进行对账（防止乱序旧事件污染），
 * 仅移出精选频道时严禁误删共享正排 Hash。
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
@RequiredArgsConstructor
public class PostUpdateEventHandler implements PostEventHandler {

    private static final Set<String> SUPPORTED = Set.of(
            PoolConstants.POST_EVENT_UPDATE,
            PoolConstants.POST_EVENT_AUDIENCE_EXCHANGE
    );

    private final PostRedisIndexSyncSupport syncSupport;
    private final PostIndexPersistenceService persistenceService;
    private final InvertedIndexCacheManager invertedIndexCacheManager;
    private final PostMetadataLoader postMetadataLoader;
    private final PoolMetrics metrics;

    @Override
    public Set<String> supportedEventTypes() {
        return SUPPORTED;
    }

    @Override
    public void handle(PostChangeEvent event, PostEventContext context) {
        if (PoolConstants.POST_EVENT_AUDIENCE_EXCHANGE.equals(event.getEventType())) {
            handleAudienceExchange(event, context);
            return;
        }
        handleUpdate(event, context);
    }

    private void handleUpdate(PostChangeEvent event, PostEventContext context) {
        List<Integer> audiences;
        try {
            audiences = syncSupport.resolveTargetAudiences(event, context);
        } catch (Exception ex) {
            context.markDbFailed();
            log.error("[pool-event] 更新事件解析目标频道失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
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
                    log.error("[pool-event] featured 更新同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } catch (Exception ex) {
                    context.markDbFailed();
                    log.error("[pool-event] featured 更新同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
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
                    log.error("[pool-event] discover 更新同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                } catch (Exception ex) {
                    context.markDbFailed();
                    log.error("[pool-event] discover 更新同步失败: postId={}, err={}", event.postIdValue(), ex.getMessage());
                }
            } else {
                context.incrementSkipAudience();
                log.warn("[pool-event] 更新事件跳过未知受众值: postId={}, audience={}", event.postIdValue(), audience);
            }
        }
    }

    private void handleAudienceExchange(PostChangeEvent evt, PostEventContext context) {
        if (context.getDiscoverBatchErr() != null && PostEventBatchPlanner.eventTargetsDiscover(evt)) {
            context.markDbFailed();
            return;
        }
        try {
            doAudienceExchange(evt, context);
        } catch (StorageException ex) {
            context.markStorageFailure(ex);
            log.error("[pool-event] 受众迁移处理失败: postId={}, err={}", evt.postIdValue(), ex.getMessage());
        } catch (Exception ex) {
            context.markDbFailed();
            log.error("[pool-event] 受众迁移处理失败: postId={}, err={}", evt.postIdValue(), ex.getMessage());
        }
    }

    private void doAudienceExchange(PostChangeEvent evt, PostEventContext context) {
        long postId = evt.postIdValue();
        DiscoverMetadataBundle batch = context.getDiscoverBatch();

        // 涉及 discover 的受众迁移以主库快照为唯一真相源进行对账，防止乱序旧事件污染
        if (PostEventBatchPlanner.eventTargetsDiscover(evt)) {
            PostEntity post = (batch != null)
                    ? batch.posts().get(postId)
                    : postMetadataLoader.loadSinglePostOnceWithRetry(postId);
            if (post == null) {
                return;
            }
            Map<Long, List<TagEntity>> tags = (batch != null)
                    ? batch.tagsByPostId()
                    : postMetadataLoader.loadTagsByPostIds(List.of(postId));
            Map<Long, PostStatisticsEntity> stats = (batch != null)
                    ? batch.statsByPostId()
                    : postMetadataLoader.loadStatsByPostIds(List.of(postId));
            Map<Long, PostScenePinEntity> pins = (batch != null)
                    ? batch.activePinsByPostId()
                    : postMetadataLoader.loadActivePinsMap(PoolConstants.SCENE_DISCOVER, Instant.now().getEpochSecond());

            syncSupport.syncDiscoverLoadedPost(evt, PoolRedisKeys.DISCOVER_INVERTED_INDEX, post, tags, stats, pins);

            boolean featuredTargeted = PoolConstants.expandTargetAudiences(post.getTargetAudience())
                    .contains(PoolConstants.TARGET_AUDIENCE_FEATURED);
            if (featuredTargeted && !Boolean.TRUE.equals(post.getIsDeleted())) {
                PostChangeEvent latest = new PostChangeEvent();
                latest.setEventType(evt.getEventType());
                latest.setPostId(postId);
                latest.setStatus(post.getStatus() != null ? post.getStatus() : PoolConstants.POST_STATUS_UNPUBLISHED);
                latest.setPublishedAt(post.effectivePublishTimeUnix());
                latest.setUpdatedAt(post.getUpdatedAt());
                latest.setRealLikeCount(post.getRealLikeCount() != null ? post.getRealLikeCount() : 0);
                syncSupport.syncFeaturedPost(latest, PoolRedisKeys.FEATURED_INVERTED_INDEX, false);
            } else {
                // 仅移出 featured 频道时只删 featured 倒排，严禁误删共享正排 Hash
                try {
                    persistenceService.removeFeaturedReverseOnly(PoolRedisKeys.FEATURED_INVERTED_INDEX, postId);
                } catch (Exception ex) {
                    throw StorageException.db("audience_exchange delete featured PG: " + ex.getMessage(), ex);
                }
                if (invertedIndexCacheManager != null && invertedIndexCacheManager.isAvailable()) {
                    try {
                        invertedIndexCacheManager.zRem(PoolRedisKeys.FEATURED_INVERTED_INDEX, Long.toString(postId));
                    } catch (Exception ex) {
                        throw StorageException.redis("audience_exchange zrem featured: " + ex.getMessage(), ex);
                    }
                }
            }
            return;
        }

        List<Integer> oldAudiences = PoolConstants.expandTargetAudiences(evt.getOldTargetAudience());
        List<Integer> newAudiences = PoolConstants.expandTargetAudiences(evt.getTargetAudience());
        if (oldAudiences.isEmpty() || newAudiences.isEmpty()) {
            metrics.recordPostEventDrop("empty_audience", evt.getEventType());
            return;
        }
        if (new HashSet<>(oldAudiences).equals(new HashSet<>(newAudiences))) {
            return;
        }

        if (evt.getStatus() != PoolConstants.POST_STATUS_PUBLISHED) {
            Set<Integer> all = new LinkedHashSet<>(oldAudiences);
            all.addAll(newAudiences);
            for (int aud : all) {
                String idx = PostRedisIndexSyncSupport.audienceIndexName(aud);
                if (idx == null) {
                    continue;
                }
                persistenceService.deleteDiscoverInverted(idx, postId);
                if (invertedIndexCacheManager != null && invertedIndexCacheManager.isAvailable()) {
                    invertedIndexCacheManager.zRem(idx, Long.toString(postId));
                }
            }
            return;
        }

        List<Integer> removed = oldAudiences.stream().filter(a -> !newAudiences.contains(a)).toList();
        List<Integer> added = newAudiences.stream().filter(a -> !oldAudiences.contains(a)).toList();
        int pairs = Math.min(removed.size(), added.size());
        long publishTime = evt.publishedAtUnix();
        String member = Long.toString(postId);

        for (int i = 0; i < pairs; i++) {
            String oldIdx = PostRedisIndexSyncSupport.audienceIndexName(removed.get(i));
            String newIdx = PostRedisIndexSyncSupport.audienceIndexName(added.get(i));
            String newType = PostRedisIndexSyncSupport.audienceIndexType(added.get(i));
            if (oldIdx == null || newIdx == null) {
                continue;
            }
            persistenceService.exchangeInvertedIndex(postId, oldIdx, newIdx, newType);
            if (invertedIndexCacheManager != null && invertedIndexCacheManager.isAvailable()) {
                invertedIndexCacheManager.exchangeAudienceIndex(
                        oldIdx, newIdx, PoolRedisKeys.postHashKey(postId), member, (double) publishTime, evt.getUpdatedAt()
                );
            }
        }
        for (int i = pairs; i < removed.size(); i++) {
            int aud = removed.get(i);
            String idx = PostRedisIndexSyncSupport.audienceIndexName(aud);
            if (idx != null) {
                if (aud == PoolConstants.TARGET_AUDIENCE_FEATURED) {
                    syncSupport.deleteFeaturedPost(idx, postId);
                } else {
                    syncSupport.deleteDiscoverPost(idx, postId);
                }
            }
        }
        for (int i = pairs; i < added.size(); i++) {
            int aud = added.get(i);
            if (aud == PoolConstants.TARGET_AUDIENCE_FEATURED) {
                syncSupport.syncFeaturedPost(evt, PoolRedisKeys.FEATURED_INVERTED_INDEX, false);
            } else if (aud == PoolConstants.TARGET_AUDIENCE_DISCOVER) {
                syncSupport.syncDiscoverPost(evt, PoolRedisKeys.DISCOVER_INVERTED_INDEX, context);
            }
        }
    }
}
