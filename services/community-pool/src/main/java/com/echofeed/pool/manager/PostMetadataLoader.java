package com.echofeed.pool.manager;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.echofeed.pool.config.PoolAsyncConfiguration;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.entity.PostStatisticsEntity;
import com.echofeed.pool.entity.PostStatsBatchItem;
import com.echofeed.pool.entity.PostStatsDelta;
import com.echofeed.pool.entity.PostTagJoinRow;
import com.echofeed.pool.entity.TagEntity;
import com.echofeed.pool.mapper.PostMapper;
import com.echofeed.pool.mapper.PostScenePinMapper;
import com.echofeed.pool.mapper.PostStatisticsMapper;
import com.echofeed.pool.mapper.PostTagRelationMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * 帖子多表元数据与行为统计统一加载/批写管理器。
 * <p>
 * 收敛原本散落在 {@code FeedQueryService}/{@code PostEventProcessor}/{@code RecoveryService} 中的三份重复 PG 拼装逻辑，
 * 使用 Spring 托管虚拟线程执行器并行加载 {@code posts + tags + post_statistics + tbl_post_scene_pins}，
 * 并在不阻塞消费线程（零线程休眠阻塞）的前提下提供单次短暂回查及防外键毒丸分块批写统计能力。
 */
@Slf4j
@Component
public class PostMetadataLoader {

    /**
     * 每条统计项占 5 个 SQL 绑定参数，每批 500 条仅占 2,500 参数，远低于 PostgreSQL 65,535 参数上限。
     */
    public static final int STATS_UPSERT_CHUNK_SIZE = 500;

    private final PostMapper postMapper;
    private final PostTagRelationMapper tagRelationMapper;
    private final PostStatisticsMapper statisticsMapper;
    private final PostScenePinMapper scenePinMapper;
    private final AsyncTaskExecutor virtualTaskExecutor;

    @Autowired
    public PostMetadataLoader(
            PostMapper postMapper,
            PostTagRelationMapper tagRelationMapper,
            PostStatisticsMapper statisticsMapper,
            PostScenePinMapper scenePinMapper,
            @Qualifier(PoolAsyncConfiguration.POOL_VIRTUAL_TASK_EXECUTOR)
            ObjectProvider<AsyncTaskExecutor> virtualTaskExecutorProvider
    ) {
        this(
                postMapper,
                tagRelationMapper,
                statisticsMapper,
                scenePinMapper,
                virtualTaskExecutorProvider != null ? virtualTaskExecutorProvider.getIfAvailable() : null
        );
    }

    public PostMetadataLoader(
            PostMapper postMapper,
            PostTagRelationMapper tagRelationMapper,
            PostStatisticsMapper statisticsMapper,
            PostScenePinMapper scenePinMapper,
            AsyncTaskExecutor virtualTaskExecutor
    ) {
        this.postMapper = postMapper;
        this.tagRelationMapper = tagRelationMapper;
        this.statisticsMapper = statisticsMapper;
        this.scenePinMapper = scenePinMapper;
        this.virtualTaskExecutor = virtualTaskExecutor;
    }

    /**
     * 并行加载主发现流正排拼装所需的四类 PG 元数据（使用 Spring 托管虚拟线程执行器，单测无执行器时回退同步加载）。
     */
    public DiscoverMetadataBundle loadDiscoverMetadataParallel(Collection<Long> postIds, long nowUnix) {
        List<Long> uniqueIds = uniquePositiveIds(postIds);
        if (uniqueIds.isEmpty() || postMapper == null) {
            return DiscoverMetadataBundle.empty();
        }

        List<PostEntity> posts;
        Map<Long, List<TagEntity>> tagsByPostId;
        Map<Long, PostStatisticsEntity> statsByPostId;
        Map<Long, PostScenePinEntity> activePinsByPostId;

        if (virtualTaskExecutor != null) {
            CompletableFuture<List<PostEntity>> postsFuture =
                    CompletableFuture.supplyAsync(() -> postMapper.findByIdsDirect(uniqueIds), virtualTaskExecutor);
            CompletableFuture<Map<Long, List<TagEntity>>> tagsFuture =
                    CompletableFuture.supplyAsync(() -> loadTagsByPostIds(uniqueIds), virtualTaskExecutor);
            CompletableFuture<Map<Long, PostStatisticsEntity>> statsFuture =
                    CompletableFuture.supplyAsync(() -> loadStatsByPostIds(uniqueIds), virtualTaskExecutor);
            CompletableFuture<Map<Long, PostScenePinEntity>> pinsFuture =
                    CompletableFuture.supplyAsync(() -> loadActivePinsMap(PoolConstants.SCENE_DISCOVER, nowUnix), virtualTaskExecutor);

            posts = postsFuture.join();
            tagsByPostId = tagsFuture.join();
            statsByPostId = statsFuture.join();
            activePinsByPostId = pinsFuture.join();
        } else {
            posts = postMapper.findByIdsDirect(uniqueIds);
            tagsByPostId = loadTagsByPostIds(uniqueIds);
            statsByPostId = loadStatsByPostIds(uniqueIds);
            activePinsByPostId = loadActivePinsMap(PoolConstants.SCENE_DISCOVER, nowUnix);
        }

        Map<Long, PostEntity> postMap = indexPosts(posts);
        return new DiscoverMetadataBundle(postMap, tagsByPostId, statsByPostId, activePinsByPostId);
    }

    /**
     * 供 Kafka 事件批次预加载主发现流元数据：缺失 ID 仅执行一次无阻塞即时回查（彻底消除消费线程阻塞休眠）。
     */
    public DiscoverMetadataBundle loadDiscoverBatchForEvents(Collection<Long> postIds) {
        List<Long> uniqueIds = uniquePositiveIds(postIds);
        if (uniqueIds.isEmpty() || postMapper == null) {
            return DiscoverMetadataBundle.empty();
        }

        Map<Long, PostEntity> postMap = new HashMap<>(uniqueIds.size());
        addPosts(postMap, postMapper.findByIdsDirect(uniqueIds));

        List<Long> missing = new ArrayList<>();
        for (Long id : uniqueIds) {
            if (!postMap.containsKey(id)) {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            log.debug("[pool-meta] 首批回查未命中，执行一次即时无休眠复查: missing={}", missing);
            addPosts(postMap, postMapper.findByIdsDirect(missing));
        }

        List<Long> aliveIds = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (PostEntity p : postMap.values()) {
            if (p != null && p.getId() != null && !Boolean.TRUE.equals(p.getIsDeleted()) && seen.add(p.getId())) {
                aliveIds.add(p.getId());
            }
        }
        if (aliveIds.isEmpty()) {
            return new DiscoverMetadataBundle(postMap, Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap());
        }

        Map<Long, List<TagEntity>> tags = loadTagsByPostIds(aliveIds);
        Map<Long, PostStatisticsEntity> stats = loadStatsByPostIds(aliveIds);
        Map<Long, PostScenePinEntity> pins = loadActivePinsMap(PoolConstants.SCENE_DISCOVER, Instant.now().getEpochSecond());
        return new DiscoverMetadataBundle(postMap, tags, stats, pins);
    }

    /**
     * 查询单条帖子（未命中时仅执行一次无休眠即时回查，绝不阻塞消费线程）。
     */
    public PostEntity loadSinglePostOnceWithRetry(long postId) {
        if (postMapper == null || postId <= 0L) {
            return null;
        }
        PostEntity post = postMapper.findByIdDirect(postId);
        if (post == null) {
            post = postMapper.findByIdDirect(postId);
        }
        return post;
    }

    /**
     * 批量查询帖子关联标签，返回按 {@code post_id} 分组的映射。
     */
    public Map<Long, List<TagEntity>> loadTagsByPostIds(Collection<Long> postIds) {
        if (tagRelationMapper == null || postIds == null || postIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<PostTagJoinRow> rows = tagRelationMapper.findTagsByPostIds(postIds);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, List<TagEntity>> out = new LinkedHashMap<>();
        for (PostTagJoinRow row : rows) {
            if (row != null && row.getPostId() != null) {
                out.computeIfAbsent(row.getPostId(), k -> new ArrayList<>()).add(row.toTagEntity());
            }
        }
        return out;
    }

    /**
     * 批量查询帖子统计汇总，返回按 {@code post_id} 索引的映射。
     */
    public Map<Long, PostStatisticsEntity> loadStatsByPostIds(Collection<Long> postIds) {
        if (statisticsMapper == null || postIds == null || postIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<PostStatisticsEntity> rows = statisticsMapper.findByPostIds(postIds);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, PostStatisticsEntity> out = new LinkedHashMap<>(rows.size());
        for (PostStatisticsEntity row : rows) {
            if (row != null && row.getPostId() != null) {
                out.put(row.getPostId(), row);
            }
        }
        return out;
    }

    /**
     * 通过 MyBatis-Plus {@link LambdaQueryWrapper} 查询指定场景当前未过期的生效置顶记录（强置顶优先）。
     */
    public Map<Long, PostScenePinEntity> loadActivePinsMap(String scene, long nowUnix) {
        if (scenePinMapper == null || scene == null || scene.isBlank()) {
            return Collections.emptyMap();
        }
        LambdaQueryWrapper<PostScenePinEntity> wrapper = new LambdaQueryWrapper<PostScenePinEntity>()
                .select(
                        PostScenePinEntity::getId,
                        PostScenePinEntity::getScene,
                        PostScenePinEntity::getPostRecordId,
                        PostScenePinEntity::getPinType,
                        PostScenePinEntity::getPinnedAt,
                        PostScenePinEntity::getExpireAt,
                        PostScenePinEntity::getOperatorId,
                        PostScenePinEntity::getCreatedAt,
                        PostScenePinEntity::getUpdatedAt
                )
                .eq(PostScenePinEntity::getScene, scene.trim())
                .gt(PostScenePinEntity::getExpireAt, nowUnix)
                .orderByAsc(PostScenePinEntity::getPinType)
                .orderByDesc(PostScenePinEntity::getPinnedAt)
                .orderByDesc(PostScenePinEntity::getId);

        List<PostScenePinEntity> pins = scenePinMapper.selectList(wrapper);
        if (pins == null || pins.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, PostScenePinEntity> out = new LinkedHashMap<>(pins.size());
        for (PostScenePinEntity pin : pins) {
            if (pin != null && pin.getPostRecordId() != null) {
                out.putIfAbsent(pin.getPostRecordId(), pin);
            }
        }
        return out;
    }

    /**
     * 过滤非正 {@code post_id}、按 {@code post_id} 升序稳定排序防止死锁，并按 500 条分块调用 XML 防外键毒丸批量自增 SQL。
     */
    public void incrementPostStatistics(Map<Long, PostStatsDelta> counters) {
        List<PostStatsBatchItem> sortedItems = prepareSortedStatsBatchItems(counters);
        if (sortedItems.isEmpty() || statisticsMapper == null) {
            return;
        }
        for (int start = 0; start < sortedItems.size(); start += STATS_UPSERT_CHUNK_SIZE) {
            int end = Math.min(start + STATS_UPSERT_CHUNK_SIZE, sortedItems.size());
            statisticsMapper.incrementCountersBatch(sortedItems.subList(start, end));
        }
    }

    /**
     * 规范化并升序排列统计批写项（过滤 {@code postId <= 0}，便于单测直接断言防毒丸与死锁防护排序）。
     */
    public static List<PostStatsBatchItem> prepareSortedStatsBatchItems(Map<Long, PostStatsDelta> counters) {
        if (counters == null || counters.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> validPostIds = new ArrayList<>(counters.size());
        for (Map.Entry<Long, PostStatsDelta> entry : counters.entrySet()) {
            Long postId = entry.getKey();
            PostStatsDelta delta = entry.getValue();
            if (postId == null || postId <= 0L || delta == null) {
                continue;
            }
            validPostIds.add(postId);
        }
        if (validPostIds.isEmpty()) {
            return Collections.emptyList();
        }
        Collections.sort(validPostIds);
        List<PostStatsBatchItem> out = new ArrayList<>(validPostIds.size());
        for (Long postId : validPostIds) {
            PostStatsDelta delta = counters.get(postId);
            out.add(new PostStatsBatchItem(
                    postId,
                    delta.getValidViewDelta(),
                    delta.getFinishReadDelta(),
                    delta.getExposureCountDelta(),
                    delta.getPageViewDelta()
            ));
        }
        return out;
    }

    /**
     * 保序提取正整数 ID 列表。
     */
    public static List<Long> uniquePositiveIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> set = new LinkedHashSet<>(ids.size());
        for (Long id : ids) {
            if (id != null && id > 0L) {
                set.add(id);
            }
        }
        return new ArrayList<>(set);
    }

    private static Map<Long, PostEntity> indexPosts(List<PostEntity> list) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, PostEntity> map = new LinkedHashMap<>(list.size());
        addPosts(map, list);
        return map;
    }

    private static void addPosts(Map<Long, PostEntity> map, List<PostEntity> list) {
        if (list == null) {
            return;
        }
        for (PostEntity p : list) {
            if (p == null) {
                continue;
            }
            if (p.getId() != null && p.getId() > 0L) {
                map.put(p.getId(), p);
            }
            if (p.getPostId() != null && p.getPostId() > 0L) {
                map.put(p.getPostId(), p);
            }
        }
    }

    /**
     * 帖子四表元数据聚合快照包。
     */
    public record DiscoverMetadataBundle(
            Map<Long, PostEntity> posts,
            Map<Long, List<TagEntity>> tagsByPostId,
            Map<Long, PostStatisticsEntity> statsByPostId,
            Map<Long, PostScenePinEntity> activePinsByPostId
    ) {
        public static DiscoverMetadataBundle empty() {
            return new DiscoverMetadataBundle(
                    Collections.emptyMap(),
                    Collections.emptyMap(),
                    Collections.emptyMap(),
                    Collections.emptyMap()
            );
        }
    }
}
