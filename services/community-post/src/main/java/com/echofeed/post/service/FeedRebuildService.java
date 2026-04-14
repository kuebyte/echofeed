package com.echofeed.post.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.redis.DistributedLockHelper;
import io.github.kuebyte.base.redis.LuaScriptExecutor;
import io.github.kuebyte.base.redis.RedisBatchHelper;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.constant.FeedRedisKeys;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostStatisticsEntity;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.manager.PostMetricsManager;
import com.echofeed.post.mapper.PostMapper;
import com.echofeed.post.vo.feed.FeedRebuildResultVO;
import com.echofeed.post.vo.tag.TagVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBatch;
import org.redisson.api.RLock;
import org.redisson.api.RScoredSortedSetAsync;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Feed 倒排（{@code community:feed:inverted:<scene>}）与正排 18 字段 Hash（{@code community:post:<id>}）全量重建服务：
 * <ul>
 *     <li>通过 {@link DistributedLockHelper} Watchdog 分布式锁防止同场景并发重建；</li>
 *     <li>通过 {@link RedisBatchHelper} Pipeline（{@link StringCodec#INSTANCE}）批量写入临时 ZSET 与正排 Hash；</li>
 *     <li>通过外置 Lua {@code lua/feed_rename_persist.lua} 原子执行 {@code RENAME + PERSIST}，避免切换窗口继承临时 TTL。</li>
 * </ul>
 */
@Slf4j
@Service
public class FeedRebuildService {

    private static final String LUA_FEED_RENAME_PERSIST = "lua/feed_rename_persist.lua";

    private final PostMapper postMapper;
    private final TagService tagService;
    private final PostMetricsManager metricsManager;
    private final DistributedLockHelper distributedLockHelper;
    private final RedisBatchHelper redisBatchHelper;
    private final LuaScriptExecutor luaScriptExecutor;
    private final RedissonClient redissonClient;
    private final CommunityPostProperties properties;
    private final ObjectMapper objectMapper;

    @Autowired
    public FeedRebuildService(
            PostMapper postMapper,
            TagService tagService,
            PostMetricsManager metricsManager,
            ObjectProvider<DistributedLockHelper> lockHelperProvider,
            ObjectProvider<RedisBatchHelper> batchHelperProvider,
            ObjectProvider<LuaScriptExecutor> luaScriptExecutorProvider,
            ObjectProvider<RedissonClient> redissonProvider,
            CommunityPostProperties properties,
            ObjectMapper objectMapper
    ) {
        this(
                postMapper,
                tagService,
                metricsManager,
                lockHelperProvider != null ? lockHelperProvider.getIfAvailable() : null,
                batchHelperProvider != null ? batchHelperProvider.getIfAvailable() : null,
                luaScriptExecutorProvider != null ? luaScriptExecutorProvider.getIfAvailable() : null,
                redissonProvider != null ? redissonProvider.getIfAvailable() : null,
                properties,
                objectMapper
        );
    }

    /**
     * 供单元测试直接构造。
     */
    public FeedRebuildService(
            PostMapper postMapper,
            TagService tagService,
            PostMetricsManager metricsManager,
            DistributedLockHelper distributedLockHelper,
            RedisBatchHelper redisBatchHelper,
            LuaScriptExecutor luaScriptExecutor,
            RedissonClient redissonClient,
            CommunityPostProperties properties,
            ObjectMapper objectMapper
    ) {
        this.postMapper = postMapper;
        this.tagService = tagService;
        this.metricsManager = metricsManager;
        this.distributedLockHelper = distributedLockHelper;
        this.redisBatchHelper = redisBatchHelper;
        this.luaScriptExecutor = luaScriptExecutor != null
                ? luaScriptExecutor
                : (redissonClient != null ? new LuaScriptExecutor(redissonClient) : null);
        this.redissonClient = redissonClient;
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
    }

    /**
     * 供定时任务遍历重建所有已配置场景（多副本抢锁失败静默跳过，不报错）。
     */
    public void rebuildAllConfiguredScenes() {
        for (String scene : properties.getFeed().getValidScenes()) {
            try {
                rebuildSceneInternal(scene, false);
            } catch (Exception ex) {
                log.error("[feed-rebuild] 定时重建场景失败 scene={}: {}", scene, ex.getMessage(), ex);
            }
        }
    }

    public boolean isValidScene(String scene) {
        if (scene == null || scene.isBlank()) {
            return false;
        }
        String trimmed = scene.trim().toLowerCase(Locale.ROOT);
        List<String> configured = properties.getFeed().getValidScenes();
        if (configured != null && !configured.isEmpty()) {
            return configured.stream().anyMatch(s -> s != null && s.trim().equalsIgnoreCase(trimmed));
        }
        return PostConstants.SCENE_DISCOVER.equals(trimmed) || PostConstants.SCENE_FEATURED.equals(trimmed);
    }

    /**
     * 管理端触发指定场景全量倒排与正排重建（持 Watchdog 分布式锁，最后通过外置 Lua 原子 RENAME + PERSIST）。
     */
    public FeedRebuildResultVO rebuildScene(String rawScene) {
        return rebuildSceneInternal(rawScene, true);
    }

    private FeedRebuildResultVO rebuildSceneInternal(String rawScene, boolean throwOnLockBusy) {
        if (!isValidScene(rawScene)) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "无效的重建场景: " + rawScene);
        }
        if (redissonClient == null || redisBatchHelper == null || distributedLockHelper == null) {
            throw new BusinessException(PostErrorCode.FEED_REBUILD_FAILED, "Redis 客户端未就绪，无法重建 Feed");
        }
        String scene = rawScene.trim().toLowerCase(Locale.ROOT);
        String lockKey = FeedRedisKeys.rebuildLockKey(scene);
        RLock lock = distributedLockHelper.getLock(lockKey);
        boolean locked;
        try {
            locked = lock.tryLock(0L, -1L, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(PostErrorCode.FEED_REBUILD_FAILED, "获取重建锁中断");
        }
        if (!locked) {
            if (throwOnLockBusy) {
                throw new BusinessException(PostErrorCode.FEED_REBUILD_FAILED, "该场景正在重建中，请稍后重试");
            }
            log.info("[feed-rebuild] 场景正在被其他实例重建，本次定时任务正常跳过 scene={}", scene);
            return null;
        }

        long startMs = System.currentTimeMillis();
        CommunityPostProperties.FeedConfig cfg = properties.getFeed();
        String invertedKey = FeedRedisKeys.invertedKey(cfg.getInvertedKeyPattern(), scene);
        String tmpKey = FeedRedisKeys.tmpInvertedKey(
                cfg.getInvertedKeyPattern(), scene, UUID.randomUUID().toString().substring(0, 8));
        Duration tmpTtl = cfg.getTmpKeyTtl() != null && cfg.getTmpKeyTtl().toSeconds() > 0L
                ? cfg.getTmpKeyTtl()
                : Duration.ofMinutes(15);
        int batchSize = Math.max(cfg.getRebuildBatchSize(), 50);
        int flushSize = Math.max(cfg.getPipelineFlushSize(), 50);
        short audienceValue = PostDomainRules.sceneToAudience(scene);

        long scanned = 0L;
        long writtenMembers = 0L;
        long writtenHashes = 0L;
        try {
            long lastId = 0L;
            long nowSec = Instant.now().getEpochSecond();
            while (true) {
                List<PostEntity> batch = postMapper.listPublishedBatchByAudience(audienceValue, lastId, batchSize);
                if (batch == null || batch.isEmpty()) {
                    break;
                }
                scanned += batch.size();
                lastId = batch.getLast().getId();

                List<Long> postIds = batch.stream().map(PostEntity::getId).toList();
                Map<Long, List<TagVO>> tagsMap = tagService.batchGetTagsByPostIds(postIds);
                Map<Long, PostStatisticsEntity> statsMap = metricsManager.batchGetRawStats(postIds);

                for (int i = 0; i < batch.size(); i += flushSize) {
                    List<PostEntity> chunk = batch.subList(i, Math.min(i + flushSize, batch.size()));
                    redisBatchHelper.execute((RBatch rBatch) -> {
                        RScoredSortedSetAsync<String> tmpZset = rBatch.getScoredSortedSet(tmpKey, StringCodec.INSTANCE);
                        for (PostEntity post : chunk) {
                            long score = (post.getPublishedAt() != null && post.getPublishedAt() > 0L)
                                    ? post.getPublishedAt()
                                    : (post.getCreatedAt() != null ? post.getCreatedAt() : nowSec);
                            tmpZset.addAsync((double) score, Long.toString(post.getId()));

                            String hashKey = FeedRedisKeys.postHashKey(cfg.getPostHashKeyPattern(), post.getId());
                            Map<String, String> fields = buildPostForwardHash(
                                    post,
                                    tagsMap.getOrDefault(post.getId(), List.of()),
                                    statsMap.get(post.getId()),
                                    nowSec
                            );
                            rBatch.<String, String>getMap(hashKey, StringCodec.INSTANCE).putAllAsync(fields);
                        }
                        tmpZset.expireAsync(tmpTtl);
                    });
                    writtenMembers += chunk.size();
                    writtenHashes += chunk.size();
                }

                if (batch.size() < batchSize) {
                    break;
                }
            }

            if (writtenMembers > 0L) {
                // 使用外置 Lua 原子执行 RENAME + PERSIST，确保正式倒排索引不会继承临时键 TTL
                luaScriptExecutor.evalSha(
                        LUA_FEED_RENAME_PERSIST,
                        RScript.Mode.READ_WRITE,
                        RScript.ReturnType.INTEGER,
                        List.of(tmpKey, invertedKey)
                );
            } else {
                redissonClient.getKeys().delete(invertedKey, tmpKey);
            }
            long durationMs = System.currentTimeMillis() - startMs;
            log.info("[feed-rebuild] 场景重建完成 scene={} scanned={} zset={} hashes={} durationMs={}",
                    scene, scanned, writtenMembers, writtenHashes, durationMs);
            return new FeedRebuildResultVO(scene, scanned, writtenMembers, writtenHashes, durationMs);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            try {
                redissonClient.getKeys().delete(tmpKey);
            } catch (Exception ignored) {
            }
            log.error("[feed-rebuild] 场景重建失败 scene={}: {}", scene, ex.getMessage(), ex);
            throw new BusinessException(PostErrorCode.FEED_REBUILD_FAILED, "Feed重建执行失败: " + ex.getMessage());
        } finally {
            distributedLockHelper.unlockSafely(lock);
        }
    }

    /**
     * 构造与 {@code community-pool} 约定的 18 字段正排 Hash 映射。
     */
    public Map<String, String> buildPostForwardHash(
            PostEntity post,
            List<TagVO> tags,
            PostStatisticsEntity stats,
            long nowSec
    ) {
        boolean online = !Boolean.TRUE.equals(post.getIsDeleted())
                && post.getStatus() != null
                && post.getStatus() == PostStatus.PUBLISHED.getCode();
        boolean effectivePinned = Boolean.TRUE.equals(post.getIsPinned())
                && (post.getPinnedExpireAt() == null || post.getPinnedExpireAt() > nowSec);
        long publishTime = (post.getPublishedAt() != null && post.getPublishedAt() > 0L)
                ? post.getPublishedAt()
                : (post.getCreatedAt() != null ? post.getCreatedAt() : 0L);

        List<String> tagNames = tags != null ? tags.stream().map(TagVO::getName).toList() : List.of();
        String tagsJson = "[]";
        try {
            tagsJson = objectMapper.writeValueAsString(tagNames);
        } catch (Exception ex) {
            log.warn("[feed-rebuild] 序列化帖子标签数组失败 postId={}: {}", post.getId(), ex.getMessage());
        }

        String cover = PostDomainRules.firstNonBlank(post.getCoverUrl(), post.getCoverImageUrl(), post.getCoverThumbnail());
        String authorName = Boolean.TRUE.equals(post.getAnonymousEnabled())
                ? PostConstants.ANON_AUTHOR_NAME
                : (post.getSourceAuthor() != null ? post.getSourceAuthor() : "");
        String spaceName = Boolean.TRUE.equals(post.getAnonymousEnabled())
                ? ""
                : (post.getSourceSpace() != null ? post.getSourceSpace() : "");

        Map<String, String> map = new LinkedHashMap<>(18);
        map.put("post_id", Long.toString(post.getId()));
        map.put("status", online ? "online" : "offline");
        map.put("publish_time", Long.toString(publishTime));
        map.put("is_pinned", effectivePinned ? "1" : "0");
        map.put("is_featured", Boolean.TRUE.equals(post.getIsFeatured()) ? "1" : "0");
        map.put("pinned_expire_at", effectivePinned && post.getPinnedExpireAt() != null
                ? Long.toString(post.getPinnedExpireAt()) : "0");
        map.put("valid_view_uv", Long.toString(stats != null && stats.getValidViewCount() != null ? stats.getValidViewCount() : 0L));
        map.put("complete_read_uv", Long.toString(stats != null && stats.getFinishReadCount() != null ? stats.getFinishReadCount() : 0L));
        map.put("real_like_count", Integer.toString(post.getRealLikeCount() != null ? post.getRealLikeCount() : 0));
        map.put("base_like_count", Integer.toString(post.getBaseLikeCount() != null ? post.getBaseLikeCount() : 0));
        map.put("cover", cover);
        map.put("title", post.getTitle() != null ? post.getTitle() : "");
        map.put("summary", post.getSummary() != null ? post.getSummary() : "");
        map.put("tags", tagsJson);
        map.put("author_name", authorName);
        map.put("space_name", spaceName);
        map.put("exposure_count", Long.toString(stats != null && stats.getExposureCount() != null ? stats.getExposureCount() : 0L));
        map.put("page_view_count", Long.toString(stats != null && stats.getPageViewCount() != null ? stats.getPageViewCount() : 0L));
        return map;
    }
}
