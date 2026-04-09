package com.echofeed.post.manager;

import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.entity.PostStatisticsEntity;
import com.echofeed.post.mapper.PostStatisticsMapper;
import com.echofeed.post.vo.post.PostStatsVO;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 帖子行为统计缓存管理器：基于 PostgreSQL {@code post_statistics} 表 + Caffeine 有界 TTL 缓存，
 * 防止高并发详情/看板查询击穿数据库并严格控制本地内存上限。
 */
@Component
public class PostMetricsManager {

    private static final int DEFAULT_CACHE_MAX_SIZE = 10_000;
    private static final Duration DEFAULT_CACHE_TTL = Duration.ofSeconds(30);

    private final PostStatisticsMapper statisticsMapper;
    private final boolean cacheEnabled;
    private final Cache<Long, PostStatisticsEntity> localCache;

    public PostMetricsManager(PostStatisticsMapper statisticsMapper, CommunityPostProperties properties) {
        this.statisticsMapper = statisticsMapper;
        Duration ttl = resolveCacheTtl(properties);
        int maxSize = resolveCacheMaxSize(properties);
        this.cacheEnabled = !ttl.isZero() && !ttl.isNegative() && maxSize > 0;
        this.localCache = this.cacheEnabled
                ? Caffeine.newBuilder()
                        .maximumSize(maxSize)
                        .expireAfterWrite(ttl)
                        .build()
                : null;
    }

    /**
     * 获取单帖行为统计 VO。
     */
    public PostStatsVO getStats(long postId, int realLikeCount) {
        PostStatisticsEntity row = getRawStats(postId);
        return toVO(postId, row, realLikeCount);
    }

    /**
     * 批量查询帖子行为统计（优先读取 Caffeine 缓存，未命中部分一次回源 PG 并回填缓存）。
     */
    public Map<Long, PostStatisticsEntity> batchGetRawStats(Collection<Long> postIds) {
        if (postIds == null || postIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, PostStatisticsEntity> result = new HashMap<>(postIds.size());
        List<Long> missing = new ArrayList<>();

        if (cacheEnabled && localCache != null) {
            for (Long id : postIds) {
                if (id == null || id <= 0L) {
                    continue;
                }
                PostStatisticsEntity cached = localCache.getIfPresent(id);
                if (cached != null) {
                    result.put(id, cached);
                } else {
                    missing.add(id);
                }
            }
        } else {
            for (Long id : postIds) {
                if (id != null && id > 0L) {
                    missing.add(id);
                }
            }
        }

        if (!missing.isEmpty()) {
            List<PostStatisticsEntity> rows = statisticsMapper.findByPostIds(missing);
            Map<Long, PostStatisticsEntity> foundMap = new HashMap<>(rows != null ? rows.size() : 0);
            if (rows != null) {
                for (PostStatisticsEntity row : rows) {
                    if (row != null && row.getPostId() != null) {
                        foundMap.put(row.getPostId(), row);
                    }
                }
            }
            for (Long id : missing) {
                PostStatisticsEntity entity = foundMap.getOrDefault(id, zeroEntity(id));
                result.put(id, entity);
                if (cacheEnabled && localCache != null) {
                    localCache.put(id, entity);
                }
            }
        }
        return result;
    }

    /**
     * 查询单帖原始行为统计记录。
     */
    public PostStatisticsEntity getRawStats(long postId) {
        if (postId <= 0L) {
            return zeroEntity(postId);
        }
        if (cacheEnabled && localCache != null) {
            PostStatisticsEntity cached = localCache.getIfPresent(postId);
            if (cached != null) {
                return cached;
            }
        }
        PostStatisticsEntity row = statisticsMapper.findByPostId(postId);
        PostStatisticsEntity resolved = row != null ? row : zeroEntity(postId);
        if (cacheEnabled && localCache != null) {
            localCache.put(postId, resolved);
        }
        return resolved;
    }

    /**
     * 主动失效指定帖子的本地指标缓存。
     */
    public void evict(long postId) {
        if (localCache != null) {
            localCache.invalidate(postId);
        }
    }

    /**
     * 返回当前 Caffeine 缓存条目数（触发同步维护后读取，便于监控与单元测试断言容量上限）。
     */
    public int cacheSize() {
        if (localCache == null) {
            return 0;
        }
        localCache.cleanUp();
        return (int) localCache.estimatedSize();
    }

    private static Duration resolveCacheTtl(CommunityPostProperties properties) {
        if (properties == null || properties.getMetricsProvider() == null) {
            return DEFAULT_CACHE_TTL;
        }
        Duration ttl = properties.getMetricsProvider().getCacheTtl();
        return (ttl != null && !ttl.isNegative()) ? ttl : DEFAULT_CACHE_TTL;
    }

    private static int resolveCacheMaxSize(CommunityPostProperties properties) {
        if (properties == null || properties.getMetricsProvider() == null) {
            return DEFAULT_CACHE_MAX_SIZE;
        }
        return properties.getMetricsProvider().getCacheMaxSize();
    }

    private static PostStatisticsEntity zeroEntity(long postId) {
        PostStatisticsEntity entity = new PostStatisticsEntity();
        entity.setPostId(postId);
        entity.setValidViewCount(0L);
        entity.setFinishReadCount(0L);
        entity.setExposureCount(0L);
        entity.setPageViewCount(0L);
        return entity;
    }

    public static PostStatsVO toVO(long postId, PostStatisticsEntity row, int realLikeCount) {
        PostStatsVO vo = new PostStatsVO();
        vo.setPostId(postId);
        vo.setValidViewCount(row != null && row.getValidViewCount() != null ? row.getValidViewCount() : 0L);
        vo.setFinishReadCount(row != null && row.getFinishReadCount() != null ? row.getFinishReadCount() : 0L);
        vo.setExposureCount(row != null && row.getExposureCount() != null ? row.getExposureCount() : 0L);
        vo.setPageViewCount(row != null && row.getPageViewCount() != null ? row.getPageViewCount() : 0L);
        vo.setRealLikeCount(Math.max(realLikeCount, 0));
        return vo;
    }
}
