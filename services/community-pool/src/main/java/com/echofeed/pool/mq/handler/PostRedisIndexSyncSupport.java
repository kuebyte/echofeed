package com.echofeed.pool.mq.handler;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.CommunityInvertedIndexEntity;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.entity.PostStatisticsEntity;
import com.echofeed.pool.entity.TagEntity;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.manager.PostHashMapper;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.PostMetadataLoader.DiscoverMetadataBundle;
import com.echofeed.pool.mapper.CommunityInvertedIndexMapper;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import com.echofeed.pool.mq.handler.PostEventContext.StorageException;
import com.echofeed.pool.mq.handler.PostIndexPersistenceService.PostForeignKeyNotFoundException;
import com.echofeed.pool.service.BrowseTimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 帖子索引同步公共协作组件（PG 事务落库后执行 Redis 索引更新与倒排 ZSET 缺失自愈）。
 * <p>
 * 复用给 5 个策略处理器调用，杜绝重复代码，并严格保证所有 Redis 写操作均发生在 PG 事务提交之后。
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
@RequiredArgsConstructor
public class PostRedisIndexSyncSupport {

    private static final int REBUILD_PAGE_SIZE = 1024;

    private final PostIndexPersistenceService persistenceService;
    private final InvertedIndexCacheManager invertedIndexCacheManager;
    private final CommunityInvertedIndexMapper invertedIndexMapper;
    private final PostMetadataLoader postMetadataLoader;
    private final PostHashMapper postHashMapper;
    private final PoolMetrics metrics;

    /** 记录各 indexName 倒排 ZSET 是否已确认存在于 Redis，避免每条事件探测 EXISTS */
    private final Set<String> invertedAlive = ConcurrentHashMap.newKeySet();

    /**
     * 解析事件目标投放频道；事件未携带受众时从预加载快照或 PG 单次无休眠回查兜底。
     */
    public List<Integer> resolveTargetAudiences(PostChangeEvent evt, PostEventContext context) {
        if (evt.getTargetAudience() != null && !evt.getTargetAudience().isEmpty()) {
            return PoolConstants.expandTargetAudiences(evt.getTargetAudience());
        }
        if (PoolConstants.POST_EVENT_DELETE.equals(evt.getEventType())) {
            return List.of(PoolConstants.TARGET_AUDIENCE_DISCOVER, PoolConstants.TARGET_AUDIENCE_FEATURED);
        }
        DiscoverMetadataBundle batch = context.getDiscoverBatch();
        PostEntity post = (batch != null) ? batch.posts().get(evt.postIdValue()) : null;
        if (post == null) {
            post = postMetadataLoader.loadSinglePostOnceWithRetry(evt.postIdValue());
        }
        if (post == null) {
            log.warn("[pool-event] 解析目标频道时主库帖子不存在，安全跳过: postId={}", evt.postIdValue());
            return Collections.emptyList();
        }
        if (post.getTargetAudience() == null || post.getTargetAudience().isEmpty()) {
            throw new IllegalStateException("post " + evt.postIdValue() + " has empty target_audience");
        }
        return PoolConstants.expandTargetAudiences(post.getTargetAudience());
    }

    /**
     * 同步主发现流（discover / full 模式）帖子：加载元数据 -> PG 事务更新 -> 事务提交后更新 Redis 倒排与正排。
     */
    public void syncDiscoverPost(PostChangeEvent evt, String indexName, PostEventContext context) {
        boolean success = false;
        try {
            long postId = evt.postIdValue();
            DiscoverMetadataBundle batch = context.getDiscoverBatch();
            PostEntity post;
            Map<Long, List<TagEntity>> tags;
            Map<Long, PostStatisticsEntity> stats;
            Map<Long, PostScenePinEntity> pins;
            if (batch != null) {
                post = batch.posts().get(postId);
                tags = batch.tagsByPostId();
                stats = batch.statsByPostId();
                pins = batch.activePinsByPostId();
            } else {
                post = postMetadataLoader.loadSinglePostOnceWithRetry(postId);
                boolean alive = post != null && !Boolean.TRUE.equals(post.getIsDeleted());
                tags = alive ? postMetadataLoader.loadTagsByPostIds(List.of(postId)) : Collections.emptyMap();
                stats = alive ? postMetadataLoader.loadStatsByPostIds(List.of(postId)) : Collections.emptyMap();
                pins = postMetadataLoader.loadActivePinsMap(PoolConstants.SCENE_DISCOVER, Instant.now().getEpochSecond());
            }
            syncDiscoverLoadedPost(evt, indexName, post, tags, stats, pins);
            success = true;
        } finally {
            metrics.recordPostEvent(PoolConstants.SCENE_DISCOVER, evt.getEventType(), success);
        }
    }

    /**
     * 基于已加载的 PG 帖子元数据同步主发现流（PG 事务先行提交，Redis 紧随其后）。
     */
    public void syncDiscoverLoadedPost(
            PostChangeEvent evt,
            String indexName,
            PostEntity post,
            Map<Long, List<TagEntity>> tagsByPostId,
            Map<Long, PostStatisticsEntity> statsByPostId,
            Map<Long, PostScenePinEntity> activePinsByPostId
    ) {
        long postId = evt.postIdValue();
        if (post == null) {
            log.warn("[pool-event] 主发现流帖子回查不存在，跳过: postId={}, eventType={}", postId, evt.getEventType());
            return;
        }
        if (Boolean.TRUE.equals(post.getIsDeleted())) {
            deleteDiscoverPost(indexName, postId);
            return;
        }
        evt.setStatus(post.getStatus() != null ? post.getStatus() : PoolConstants.POST_STATUS_UNPUBLISHED);

        boolean visible = PostHashMapper.isDiscoverVisible(post);
        // 1. PG 事务提交
        try {
            persistenceService.syncDiscoverInverted(indexName, postId, visible, post.effectivePublishTimeUnix());
        } catch (Exception ex) {
            throw StorageException.db("discover sync PG inverted postId=" + postId + ": " + ex.getMessage(), ex);
        }

        // 2. 事务提交后再写 Redis 倒排 ZSET 与完整正排 Hash
        if (invertedIndexCacheManager == null || !invertedIndexCacheManager.isAvailable()) {
            log.warn("[pool-event] Redis 不可用，跳过主发现流写入: postId={}", postId);
            return;
        }
        ensureDiscoverInvertedBaseline(indexName);

        long nowUnix = Instant.now().getEpochSecond();
        boolean writeHash = PostHashMapper.isDiscoverTargeted(post) || Boolean.TRUE.equals(post.getIsDeleted());
        Map<String, String> fields = writeHash
                ? postHashMapper.buildDiscoverHashFields(
                post,
                tagsByPostId != null ? tagsByPostId.get(postId) : null,
                statsByPostId != null ? statsByPostId.get(postId) : null,
                activePinsByPostId != null ? activePinsByPostId.get(postId) : null,
                nowUnix)
                : null;
        try {
            invertedIndexCacheManager.syncDiscoverPost(
                    indexName,
                    PoolRedisKeys.postHashKey(postId),
                    Long.toString(postId),
                    (double) post.effectivePublishTimeUnix(),
                    fields,
                    writeHash,
                    visible
            );
        } catch (Exception ex) {
            invertedAlive.remove(indexName);
            throw StorageException.redis("discover sync Redis postId=" + postId + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * 同步精选频道（featured / lite 模式）发布/更新/下架状态（3 表 PG 事务先行提交，Redis 紧随其后）。
     */
    public void syncFeaturedPost(PostChangeEvent evt, String indexName, boolean forceOffline) {
        boolean success = false;
        try {
            long postId = evt.postIdValue();
            long publishTime = evt.publishedAtUnix();
            String type = evt.getEventType();
            boolean published = !forceOffline
                    && evt.getStatus() == PoolConstants.POST_STATUS_PUBLISHED
                    && !PoolConstants.POST_EVENT_UNPUBLISH.equals(type);

            // 1. 3 表 PG 事务提交
            try {
                if (published) {
                    persistenceService.syncFeaturedPublished(
                            indexName,
                            postId,
                            publishTime,
                            evt.getRealLikeCount(),
                            PoolConstants.POST_EVENT_PUBLISH.equals(type)
                    );
                } else {
                    persistenceService.syncFeaturedOffline(indexName, postId, publishTime, evt.getRealLikeCount());
                }
            } catch (PostForeignKeyNotFoundException fkEx) {
                metrics.recordPostEventDrop("post_not_found", type);
                log.warn("[pool-event] featured 写入因主表帖子不存在触发外键约束(23503)，安全跳过: postId={}", postId);
                success = true;
                return;
            } catch (Exception ex) {
                throw StorageException.db("featured sync PG postId=" + postId + ": " + ex.getMessage(), ex);
            }

            // 2. 事务提交后更新 Redis 倒排 ZSET 与最小正排字段
            if (invertedIndexCacheManager == null || !invertedIndexCacheManager.isAvailable()) {
                success = true;
                return;
            }
            Map<String, String> hashFields = new LinkedHashMap<>();
            if (published) {
                hashFields.put(PoolRedisKeys.FIELD_PUBLISH_TIME, Long.toString(publishTime));
                if (PoolConstants.POST_EVENT_PUBLISH.equals(type)) {
                    hashFields.put(PoolRedisKeys.FIELD_REAL_LIKE_COUNT, "0");
                }
                hashFields.put(PoolRedisKeys.FIELD_STATUS, PoolRedisKeys.HASH_STATUS_ONLINE);
            } else {
                hashFields.put(PoolRedisKeys.FIELD_STATUS, PoolRedisKeys.HASH_STATUS_OFFLINE);
            }
            if ((PoolConstants.POST_EVENT_UPDATE.equals(type)
                    || PoolConstants.POST_EVENT_PUBLISH.equals(type)
                    || PoolConstants.POST_EVENT_AUDIENCE_EXCHANGE.equals(type))
                    && evt.getUpdatedAt() != null && evt.getUpdatedAt() > 0L) {
                hashFields.put(PoolRedisKeys.FIELD_UPDATED_AT, Long.toString(evt.getUpdatedAt()));
            }
            try {
                invertedIndexCacheManager.syncFeaturedPost(
                        indexName,
                        PoolRedisKeys.postHashKey(postId),
                        Long.toString(postId),
                        (double) publishTime,
                        published,
                        hashFields
                );
            } catch (Exception ex) {
                throw StorageException.redis("featured sync Redis postId=" + postId + ": " + ex.getMessage(), ex);
            }
            success = true;
        } finally {
            metrics.recordPostEvent(PoolConstants.SCENE_FEATURED, evt.getEventType(), success);
        }
    }

    /**
     * 删除主发现流 PG 倒排与 Redis 索引（PG 事务提交后删 Redis）。
     */
    public void deleteDiscoverPost(String indexName, long postId) {
        try {
            persistenceService.deleteDiscoverInverted(indexName, postId);
        } catch (Exception ex) {
            throw StorageException.db("delete discover inverted PG postId=" + postId + ": " + ex.getMessage(), ex);
        }
        deletePostRedis(PoolConstants.SCENE_DISCOVER, indexName, postId);
    }

    /**
     * 删除精选频道 3 张 PG 表记录与 Redis 索引（PG 事务提交后删 Redis）。
     */
    public void deleteFeaturedPost(String indexName, long postId) {
        try {
            persistenceService.deleteFeaturedAll(indexName, postId);
        } catch (Exception ex) {
            throw StorageException.db("delete featured PG postId=" + postId + ": " + ex.getMessage(), ex);
        }
        deletePostRedis(PoolConstants.SCENE_FEATURED, indexName, postId);
    }

    /**
     * 仅删除指定场景 Redis 倒排成员与正排 Hash。
     */
    public void deletePostRedis(String audience, String indexName, long postId) {
        if (invertedIndexCacheManager == null || !invertedIndexCacheManager.isAvailable()) {
            return;
        }
        try {
            invertedIndexCacheManager.deletePostIndex(indexName, PoolRedisKeys.postHashKey(postId), Long.toString(postId));
        } catch (Exception ex) {
            throw StorageException.redis("delete " + audience + " Redis postId=" + postId + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * 倒排 ZSET 缺失自愈：按 {@code post_id} 游标分页从 PG 全量重建。
     */
    public void ensureDiscoverInvertedBaseline(String indexName) {
        if (invertedAlive.contains(indexName)) {
            return;
        }
        boolean exists;
        try {
            exists = invertedIndexCacheManager.exists(indexName);
        } catch (Exception ex) {
            throw StorageException.redis("exists check " + indexName + ": " + ex.getMessage(), ex);
        }
        if (exists) {
            invertedAlive.add(indexName);
            return;
        }

        log.warn("[pool-event] 检测到倒排 ZSET 缺失，开始从 PG 游标分页全量重建: key={}", indexName);
        long afterPostId = 0L;
        int total = 0;
        while (true) {
            List<CommunityInvertedIndexEntity> rows;
            try {
                rows = invertedIndexMapper.findByIndexNamePageAfter(indexName, afterPostId, REBUILD_PAGE_SIZE);
            } catch (Exception ex) {
                throw StorageException.db("rebuild query PG " + indexName + ": " + ex.getMessage(), ex);
            }
            if (rows == null || rows.isEmpty()) {
                break;
            }
            Map<String, Double> scores = new LinkedHashMap<>(rows.size());
            for (CommunityInvertedIndexEntity row : rows) {
                long pid = row.getPostId();
                scores.put(Long.toString(pid), (double) BrowseTimeUtils.toUnixSeconds(row.getPublishTime()));
                if (pid > afterPostId) {
                    afterPostId = pid;
                }
            }
            try {
                invertedIndexCacheManager.zAddBatch(indexName, scores, false);
            } catch (Exception ex) {
                try {
                    invertedIndexCacheManager.deleteKey(indexName);
                } catch (Exception ignored) {
                    // 清理半成品键失败不覆盖原异常
                }
                throw StorageException.redis("rebuild pipeline " + indexName + ": " + ex.getMessage(), ex);
            }
            total += rows.size();
            if (rows.size() < REBUILD_PAGE_SIZE) {
                break;
            }
        }
        log.info("[pool-event] 倒排 ZSET 自愈重建完成: key={}, count={}", indexName, total);
        invertedAlive.add(indexName);
    }

    public static String audienceIndexName(int audience) {
        if (audience == PoolConstants.TARGET_AUDIENCE_DISCOVER) {
            return PoolRedisKeys.DISCOVER_INVERTED_INDEX;
        }
        if (audience == PoolConstants.TARGET_AUDIENCE_FEATURED) {
            return PoolRedisKeys.FEATURED_INVERTED_INDEX;
        }
        return null;
    }

    public static String audienceIndexType(int audience) {
        if (audience == PoolConstants.TARGET_AUDIENCE_DISCOVER) {
            return PoolConstants.SCENE_DISCOVER;
        }
        if (audience == PoolConstants.TARGET_AUDIENCE_FEATURED) {
            return PoolConstants.SCENE_FEATURED;
        }
        return null;
    }
}
