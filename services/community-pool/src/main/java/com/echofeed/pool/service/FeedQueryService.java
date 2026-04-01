package com.echofeed.pool.service;

import com.echofeed.api.pool.dto.BrowseDurationResultDTO;
import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.ExposureItemDTO;
import com.echofeed.api.pool.dto.FeaturedForwardIndexItemDTO;
import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.CommunityInvertedIndexEntity;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.manager.ForwardIndexCacheManager;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.manager.PoolScenePolicyManager;
import com.echofeed.pool.manager.PostHashMapper;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.PostMetadataLoader.DiscoverMetadataBundle;
import com.echofeed.pool.manager.UserBehaviorCacheManager;
import com.echofeed.pool.mapper.CommunityInvertedIndexMapper;
import com.echofeed.pool.mapper.PostMapper;
import com.echofeed.pool.metrics.PoolMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内容池核心只读查询服务（覆盖倒排召回、发现流/精选流强类型正排批查、曝光次数、已点击集合与浏览时长校验）。
 * <p>
 * 仅在 {@code all} 或 {@code api} Profile 下装配；
 * 包含倒排索引查询（Redis 故障/空集自动降级 PG）、批量强类型正排快照查询（主发现流缺项/残片经
 * {@link PostMetadataLoader} 并行回源 PG 并触发外置 Lua {@code evalSha} 原子修补）及当日浏览时长校验（Redis 故障 fail-open 放行）。
 */
@Slf4j
@Service
@ConditionalOnPoolRole(PoolRole.API)
@RequiredArgsConstructor
public class FeedQueryService {

    private static final int EXPOSURE_MAX_LIMIT = 200;

    private final InvertedIndexCacheManager invertedIndexCacheManager;
    private final ForwardIndexCacheManager forwardIndexCacheManager;
    private final UserBehaviorCacheManager userBehaviorCacheManager;
    private final CommunityInvertedIndexMapper invertedIndexMapper;
    private final PostMapper postMapper;
    private final PostMetadataLoader postMetadataLoader;
    private final PoolScenePolicyManager scenePolicyManager;
    private final PostHashMapper postHashMapper;
    private final PoolMetrics metrics;

    /**
     * 返回当前生效的合法场景列表。
     */
    public List<String> validScenes() {
        return scenePolicyManager.validScenes();
    }

    /**
     * 校验并规范化倒排查询入参，非法时返回 {@code null}。
     */
    public String resolveInvertedIndexName(String indexName, String scene) {
        return scenePolicyManager.resolveInvertedIndexName(indexName, scene);
    }

    /**
     * 返回指定场景对应的倒排索引键名。
     */
    public String invertedKeyForScene(String scene) {
        return scenePolicyManager.invertedKeyForScene(scene);
    }

    /**
     * 将场景名解析为对应的正排查询模式（1=discover/full，2=featured/lite）；非法场景返回 0。
     */
    public int resolveCommunityTypeFromScene(String scene) {
        return scenePolicyManager.resolveCommunityTypeFromScene(scene);
    }

    // ── 倒排索引召回 ─────────────────────────────────────────────────────────

    /**
     * 按发布时间倒序查询频道倒排索引；Redis 不可用或 ZSET 为空时自动降级查询 PG 倒排表与在架帖子主表。
     */
    public InvertedQueryResult queryInvertedIndex(String indexName, int limit) {
        long startNanos = System.nanoTime();
        String scene = PoolScenePolicyManager.sceneFromIndex(indexName);

        if (invertedIndexCacheManager == null || !invertedIndexCacheManager.isAvailable()) {
            return fallbackInvertedToPg(indexName, scene, limit, startNanos);
        }

        try {
            long total = invertedIndexCacheManager.zCard(indexName);
            if (total == 0L) {
                log.debug("[pool-query] 倒排 Redis ZSET 为空，降级回源 PG: indexName={}", indexName);
                return fallbackInvertedToPg(indexName, scene, limit, startNanos);
            }
            List<String> members = invertedIndexCacheManager.zRevRange(indexName, limit);
            List<Long> postIds = new ArrayList<>(members.size());
            for (String m : members) {
                try {
                    postIds.add(Long.parseLong(m));
                } catch (NumberFormatException ignored) {
                    // 跳过脏成员
                }
            }
            metrics.recordInvertedQuery(startNanos, scene, "redis", true);
            return new InvertedQueryResult(postIds, total, false);
        } catch (Exception ex) {
            log.warn("[pool-query] 倒排查询 Redis 异常，自动降级直查 PG: indexName={}, err={}", indexName, ex.getMessage());
            return fallbackInvertedToPg(indexName, scene, limit, startNanos);
        }
    }

    private InvertedQueryResult fallbackInvertedToPg(String indexName, String scene, int limit, long startNanos) {
        try {
            List<Long> ids = new ArrayList<>();
            if (invertedIndexMapper != null) {
                List<CommunityInvertedIndexEntity> rows = invertedIndexMapper.findByIndexName(indexName, limit);
                if (rows != null) {
                    for (CommunityInvertedIndexEntity row : rows) {
                        if (row != null && row.getPostId() != null) {
                            ids.add(row.getPostId());
                        }
                    }
                }
            }
            if (ids.isEmpty() && postMapper != null) {
                int audience = PoolConstants.SCENE_FEATURED.equals(scene)
                        ? PoolConstants.TARGET_AUDIENCE_FEATURED
                        : PoolConstants.TARGET_AUDIENCE_DISCOVER;
                List<PostEntity> onlinePosts = postMapper.findOnlineByAudience(audience, limit);
                if (onlinePosts != null) {
                    for (PostEntity p : onlinePosts) {
                        if (p != null && p.getId() != null) {
                            ids.add(p.getId());
                        }
                    }
                }
            }
            metrics.recordInvertedQuery(startNanos, scene, "postgres", true);
            return new InvertedQueryResult(ids, ids.size(), true);
        } catch (Exception ex) {
            metrics.recordInvertedQuery(startNanos, scene, "postgres", false);
            throw ex;
        }
    }

    // ── 强类型发现流正排批量查询 ─────────────────────────────────────────────

    /**
     * 批量读取发现流（{@code community_type=1}）强类型正排快照，返回列表与入参 {@code postIds} 位置严格一一对应；
     * Redis 故障、缺失或快照残缺时并行回源 PG 并在 Redis 可用时触发外置 Lua {@code evalSha} 原子修补。
     */
    public List<DiscoverForwardIndexItemDTO> batchQueryDiscoverForwardIndex(List<Long> postIds) {
        long startNanos = System.nanoTime();
        boolean success = false;
        try {
            if (postIds == null || postIds.isEmpty()) {
                success = true;
                return Collections.emptyList();
            }

            if (forwardIndexCacheManager == null || !forwardIndexCacheManager.isAvailable()) {
                List<DiscoverForwardIndexItemDTO> pgRes = queryDiscoverFromPg(postIds);
                success = true;
                return pgRes;
            }

            Set<String> fields = new LinkedHashSet<>(PoolRedisKeys.DISCOVER_FORWARD_HASH_FIELDS);
            List<String> keys = toPostHashKeys(postIds);

            List<Map<String, String>> rawList;
            try {
                rawList = forwardIndexCacheManager.batchGetHashFields(keys, fields);
            } catch (Exception ex) {
                log.warn("[pool-query] 发现流批量查正排 Redis Pipeline 异常，降级回源 PG: count={}, err={}",
                        postIds.size(), ex.getMessage());
                List<DiscoverForwardIndexItemDTO> pgRes = queryDiscoverFromPg(postIds);
                success = true;
                return pgRes;
            }

            List<DiscoverForwardIndexItemDTO> items = new ArrayList<>(Collections.nCopies(postIds.size(), null));
            List<Integer> missIndices = new ArrayList<>();

            for (int i = 0; i < postIds.size(); i++) {
                Map<String, String> hash = i < rawList.size() ? rawList.get(i) : Collections.emptyMap();
                if (!PostHashMapper.isDiscoverSnapshotComplete(hash)) {
                    missIndices.add(i);
                } else {
                    items.set(i, postHashMapper.parseDiscoverForwardItem(hash));
                }
            }

            if (!missIndices.isEmpty()) {
                List<Long> missIds = new ArrayList<>(missIndices.size());
                for (int idx : missIndices) {
                    missIds.add(postIds.get(idx));
                }
                Map<Long, DiscoverForwardIndexItemDTO> backfilled = loadDiscoverForwardFromPg(missIds);
                for (int idx : missIndices) {
                    DiscoverForwardIndexItemDTO item = backfilled.get(postIds.get(idx));
                    if (item != null) {
                        items.set(idx, item);
                    }
                }
                log.info("[pool-query] 主发现流正排 Redis 缺项回源 PG: missCount={}, pgHit={}",
                        missIds.size(), backfilled.size());
                repairDiscoverForwardCache(backfilled);
            }

            success = true;
            return items;
        } finally {
            metrics.recordForwardQuery(startNanos, success);
        }
    }

    // ── 强类型精选流正排批量查询 ─────────────────────────────────────────────

    /**
     * 批量读取精选流（{@code community_type=2}）强类型轻量正排快照，返回列表与入参 {@code postIds} 位置严格一一对应；
     * 缺失位置保留 {@code null}，Redis 异常时降级直查 PG。
     */
    public List<FeaturedForwardIndexItemDTO> batchQueryFeaturedForwardIndex(List<Long> postIds) {
        long startNanos = System.nanoTime();
        boolean success = false;
        try {
            if (postIds == null || postIds.isEmpty()) {
                success = true;
                return Collections.emptyList();
            }

            if (forwardIndexCacheManager == null || !forwardIndexCacheManager.isAvailable()) {
                List<FeaturedForwardIndexItemDTO> pgRes = queryFeaturedFromPg(postIds);
                success = true;
                return pgRes;
            }

            Set<String> fields = new LinkedHashSet<>(PoolRedisKeys.FEATURED_FORWARD_HASH_FIELDS);
            List<String> keys = toPostHashKeys(postIds);

            List<Map<String, String>> rawList;
            try {
                rawList = forwardIndexCacheManager.batchGetHashFields(keys, fields);
            } catch (Exception ex) {
                log.warn("[pool-query] 精选流批量查正排 Redis Pipeline 异常，降级回源 PG: count={}, err={}",
                        postIds.size(), ex.getMessage());
                List<FeaturedForwardIndexItemDTO> pgRes = queryFeaturedFromPg(postIds);
                success = true;
                return pgRes;
            }

            List<FeaturedForwardIndexItemDTO> items = new ArrayList<>(Collections.nCopies(postIds.size(), null));
            for (int i = 0; i < postIds.size(); i++) {
                Map<String, String> hash = i < rawList.size() ? rawList.get(i) : Collections.emptyMap();
                if (hash != null && !hash.isEmpty() && hash.get(PoolRedisKeys.FIELD_PUBLISH_TIME) != null) {
                    items.set(i, postHashMapper.parseFeaturedForwardItem(postIds.get(i), hash));
                }
            }

            success = true;
            return items;
        } finally {
            metrics.recordForwardQuery(startNanos, success);
        }
    }

    /**
     * 通过 Spring 托管虚拟线程执行器并行加载 PG 四表元数据并直接构造主发现流强类型 DTO。
     */
    public Map<Long, DiscoverForwardIndexItemDTO> loadDiscoverForwardFromPg(List<Long> postIds) {
        if (postIds == null || postIds.isEmpty() || postMetadataLoader == null) {
            return Collections.emptyMap();
        }
        long nowUnix = Instant.now().getEpochSecond();
        DiscoverMetadataBundle bundle = postMetadataLoader.loadDiscoverMetadataParallel(postIds, nowUnix);
        if (bundle.posts().isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, DiscoverForwardIndexItemDTO> out = new LinkedHashMap<>(bundle.posts().size());
        for (PostEntity p : bundle.posts().values()) {
            if (p == null || p.getId() == null || !PostHashMapper.isDiscoverTargeted(p)) {
                continue;
            }
            DiscoverForwardIndexItemDTO dto = postHashMapper.toDiscoverForwardItem(
                    p,
                    bundle.tagsByPostId().get(p.getId()),
                    bundle.statsByPostId().get(p.getId()),
                    bundle.activePinsByPostId().get(p.getId()),
                    nowUnix
            );
            out.putIfAbsent(p.getId(), dto);
        }
        return out;
    }

    private List<DiscoverForwardIndexItemDTO> queryDiscoverFromPg(List<Long> postIds) {
        Map<Long, DiscoverForwardIndexItemDTO> loaded = loadDiscoverForwardFromPg(postIds);
        List<DiscoverForwardIndexItemDTO> out = new ArrayList<>(postIds.size());
        for (Long id : postIds) {
            out.add(loaded.get(id));
        }
        return out;
    }

    private List<FeaturedForwardIndexItemDTO> queryFeaturedFromPg(List<Long> postIds) {
        if (postMapper == null) {
            return new ArrayList<>(Collections.nCopies(postIds.size(), null));
        }
        List<Long> uniqueIds = PostMetadataLoader.uniquePositiveIds(postIds);
        List<PostEntity> posts = uniqueIds.isEmpty() ? Collections.emptyList() : postMapper.findByIdsDirect(uniqueIds);
        Map<Long, FeaturedForwardIndexItemDTO> byId = new LinkedHashMap<>();
        if (posts != null) {
            for (PostEntity p : posts) {
                if (p != null && p.getId() != null) {
                    byId.put(p.getId(), postHashMapper.toFeaturedForwardItem(p));
                }
            }
        }
        List<FeaturedForwardIndexItemDTO> out = new ArrayList<>(postIds.size());
        for (Long id : postIds) {
            out.add(byId.get(id));
        }
        return out;
    }

    private void repairDiscoverForwardCache(Map<Long, DiscoverForwardIndexItemDTO> items) {
        if (forwardIndexCacheManager == null || !forwardIndexCacheManager.isAvailable()
                || items == null || items.isEmpty()) {
            return;
        }
        Map<Long, List<String>> repairMap = new LinkedHashMap<>(items.size());
        for (Map.Entry<Long, DiscoverForwardIndexItemDTO> entry : items.entrySet()) {
            if (entry.getValue() != null) {
                repairMap.put(entry.getKey(), postHashMapper.buildRepairLuaArgs(entry.getValue()));
            }
        }
        forwardIndexCacheManager.batchRepairDiscoverSnapshots(repairMap);
    }

    // ── 用户曝光次数批量查询 ─────────────────────────────────────────────────

    /**
     * 批量查询用户对指定帖子列表的累计曝光次数；超过 200 条时仅对前 200 条访问 Redis，其余返回 0。
     */
    public List<ExposureItemDTO> queryExposure(long userId, List<Long> postIds) {
        long startNanos = System.nanoTime();
        boolean success = false;
        try {
            if (postIds == null || postIds.isEmpty()) {
                success = true;
                return Collections.emptyList();
            }

            boolean truncated = postIds.size() > EXPOSURE_MAX_LIMIT;
            int queryCount = truncated ? EXPOSURE_MAX_LIMIT : postIds.size();
            Set<String> fields = new LinkedHashSet<>(queryCount);
            for (int i = 0; i < queryCount; i++) {
                fields.add(Long.toString(postIds.get(i)));
            }

            Map<String, String> values = userBehaviorCacheManager.getHashFields(PoolRedisKeys.exposureKey(userId), fields);
            List<ExposureItemDTO> items = new ArrayList<>(postIds.size());
            for (int i = 0; i < postIds.size(); i++) {
                long pid = postIds.get(i);
                long cnt = 0L;
                if (i < queryCount) {
                    String raw = values.get(Long.toString(pid));
                    if (raw != null && !raw.isBlank()) {
                        try {
                            cnt = Long.parseLong(raw.trim());
                        } catch (NumberFormatException ignored) {
                            cnt = 0L;
                        }
                    }
                }
                items.add(new ExposureItemDTO(pid, cnt));
            }
            if (truncated) {
                log.warn("[pool-query] 曝光查询超出上限，已截断前 {} 条访问 Redis: originalCount={}, userId={}",
                        EXPOSURE_MAX_LIMIT, postIds.size(), userId);
            }
            success = true;
            return items;
        } finally {
            metrics.recordExposureQuery(startNanos, success);
        }
    }

    // ── 用户已点击帖子查询 ───────────────────────────────────────────────────

    /**
     * 查询用户全部已点击帖子 ID 列表（{@code HKEYS community:post:click:{user_id}}），键不存在返回空列表。
     */
    public List<Long> queryClicked(long userId) {
        long startNanos = System.nanoTime();
        boolean success = false;
        try {
            Set<String> fields = userBehaviorCacheManager.getHashKeys(PoolRedisKeys.clickKey(userId));
            List<Long> postIds = new ArrayList<>(fields.size());
            for (String f : fields) {
                try {
                    postIds.add(Long.parseLong(f.trim()));
                } catch (NumberFormatException ignored) {
                    // 跳过脏字段
                }
            }
            success = true;
            return postIds;
        } finally {
            metrics.recordClickedQuery(startNanos, success);
        }
    }

    // ── 当日场景浏览时长校验 ─────────────────────────────────────────────────

    /**
     * 校验用户在指定场景当日累计浏览时长是否达到阈值；Redis 故障时执行 fail-open 放行。
     */
    public BrowseDurationResultDTO validateBrowseDurationForScene(String scene, long userId) {
        long startNanos = System.nanoTime();
        long threshold = scenePolicyManager.resolveDurationLockThreshold();
        String normalizedScene = PoolRedisKeys.normalizeBrowseScene(scene);
        String dateKey = BrowseTimeUtils.browseDurationDateKey(Instant.now());
        String key = PoolRedisKeys.browseDurationKey(normalizedScene, userId, dateKey);

        long accumulated;
        if (userBehaviorCacheManager == null || !userBehaviorCacheManager.isAvailable()) {
            log.warn("[pool-query] 浏览时长校验 Redis 不可用，执行 fail-open 放行: scene={}, userId={}, threshold={}",
                    normalizedScene, userId, threshold);
            metrics.recordBrowseDuration(startNanos, "fail_open");
            return new BrowseDurationResultDTO(true, threshold, 0L);
        }

        try {
            String raw = userBehaviorCacheManager.getString(key);
            if (raw == null || raw.isBlank()) {
                metrics.recordBrowseDuration(startNanos, "missing");
                return new BrowseDurationResultDTO(true, threshold, 0L);
            }
            accumulated = Long.parseLong(raw.trim());
        } catch (Exception ex) {
            log.warn("[pool-query] 浏览时长校验 Redis GET 异常，执行 fail-open 放行: scene={}, userId={}, threshold={}, err={}",
                    normalizedScene, userId, threshold, ex.getMessage());
            metrics.recordBrowseDuration(startNanos, "fail_open");
            return new BrowseDurationResultDTO(true, threshold, 0L);
        }

        if (accumulated >= threshold) {
            metrics.recordBrowseDuration(startNanos, "limited");
            return new BrowseDurationResultDTO(false, 0L, accumulated);
        }
        metrics.recordBrowseDuration(startNanos, "valid");
        return new BrowseDurationResultDTO(true, threshold - accumulated, accumulated);
    }

    private static List<String> toPostHashKeys(List<Long> postIds) {
        List<String> keys = new ArrayList<>(postIds.size());
        for (Long postId : postIds) {
            keys.add(PoolRedisKeys.postHashKey(postId));
        }
        return keys;
    }

    /**
     * 倒排查询结果记录。
     */
    public record InvertedQueryResult(List<Long> postIds, long total, boolean fromPostgres) {
    }
}
