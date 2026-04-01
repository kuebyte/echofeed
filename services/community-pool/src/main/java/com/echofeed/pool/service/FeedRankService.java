package com.echofeed.pool.service;

import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.ExposureItemDTO;
import com.echofeed.api.pool.dto.FeedRankRequestDTO;
import com.echofeed.api.pool.dto.FeedRankResponseDTO;
import com.echofeed.api.pool.dto.RankedPostItemDTO;
import com.echofeed.api.pool.dto.ScoreComponentsDTO;
import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.config.PoolDynamicConfig;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.converter.PoolFeedConverter;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.entity.PostStatisticsEntity;
import com.echofeed.pool.entity.TagEntity;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.manager.PoolScenePolicyManager;
import com.echofeed.pool.manager.PostHashMapper;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.UserBehaviorCacheManager;
import com.echofeed.pool.mapper.PostMapper;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.service.FeedRankingEngine.RankCandidate;
import com.echofeed.pool.service.FeedRankingEngine.RankingContext;
import com.echofeed.pool.service.FeedRankingEngine.ScoredCandidate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内部 Feed 召回、多因子动态权重精排、Session 分页去重与 Redis 故障直查 PG 降级服务。
 * <p>
 * 仅在 {@code all} 或 {@code api} Profile 下装配。
 */
@Slf4j
@Service
@ConditionalOnPoolRole(PoolRole.API)
@RequiredArgsConstructor
public class FeedRankService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int DEFAULT_CANDIDATE_LIMIT = 200;
    private static final int MAX_CANDIDATE_LIMIT = 500;

    private final FeedQueryService queryService;
    private final FeedRankingEngine rankingEngine;
    private final InvertedIndexCacheManager invertedIndexCacheManager;
    private final UserBehaviorCacheManager userBehaviorCacheManager;
    private final PostMapper postMapper;
    private final PostMetadataLoader postMetadataLoader;
    private final PoolScenePolicyManager scenePolicyManager;
    private final PostHashMapper postHashMapper;
    private final PoolFeedConverter feedConverter;
    private final PoolMetrics metrics;

    /**
     * 执行完整 Feed 召回、排序与会话分页去重。
     */
    public FeedRankResponseDTO rankFeed(FeedRankRequestDTO request) {
        long startNanos = System.nanoTime();
        String scene = scenePolicyManager.resolveSceneOrThrow(request.getScene());
        int pageIndex = Math.max(0, request.getPageIndex());
        int pageSize = clamp(request.getPageSize(), 1, MAX_PAGE_SIZE, DEFAULT_PAGE_SIZE);
        int candidateLimit = clamp(request.getCandidateLimit(), pageSize, MAX_CANDIDATE_LIMIT, DEFAULT_CANDIDATE_LIMIT);
        long userId = request.getUserId() != null ? request.getUserId() : 0L;
        String sessionId = request.getSessionId() != null ? request.getSessionId().trim() : "";
        long nowUnix = Instant.now().getEpochSecond();

        boolean degraded = false;
        Map<Long, PostScenePinEntity> activePins = postMetadataLoader.loadActivePinsMap(scene, nowUnix);

        List<RankCandidate> candidates;
        if (invertedIndexCacheManager == null || !invertedIndexCacheManager.isAvailable()) {
            degraded = true;
            candidates = loadCandidatesDirectlyFromPg(scene, candidateLimit, activePins, nowUnix);
        } else {
            try {
                candidates = loadCandidatesWithRedis(scene, candidateLimit, activePins, nowUnix);
                if (candidates == null) {
                    degraded = true;
                    candidates = loadCandidatesDirectlyFromPg(scene, candidateLimit, activePins, nowUnix);
                }
            } catch (Exception ex) {
                log.warn("[pool-rank] Redis 召回或正排异常，自动降级直查 PG: scene={}, err={}", scene, ex.getMessage());
                degraded = true;
                candidates = loadCandidatesDirectlyFromPg(scene, candidateLimit, activePins, nowUnix);
            }
        }

        // 读取用户已读集合与曝光计数（游客或 Redis 异常时安全降级为空映射）
        Set<Long> readPostIds = Collections.emptySet();
        Map<Long, Long> exposureCounts = Collections.emptyMap();
        if (!degraded && userId > 0L && !candidates.isEmpty()) {
            List<Long> candidateIds = candidates.stream().map(RankCandidate::id).toList();
            try {
                readPostIds = new HashSet<>(queryService.queryClicked(userId));
                List<ExposureItemDTO> exposures = queryService.queryExposure(userId, candidateIds);
                Map<Long, Long> expMap = new LinkedHashMap<>(exposures.size());
                for (ExposureItemDTO exp : exposures) {
                    expMap.put(exp.getPostId(), exp.getExposureCount());
                }
                exposureCounts = expMap;
            } catch (Exception ex) {
                log.warn("[pool-rank] 读取用户已读/曝光状态失败，降级忽略用户特征: userId={}, err={}", userId, ex.getMessage());
                degraded = true;
            }
        }

        // 应用动态权重多因子排序
        PoolDynamicConfig.RankingDynamicConfig weights = scenePolicyManager.resolveRankingWeights();
        RankingContext rctx = new RankingContext(nowUnix, weights, readPostIds, exposureCounts);
        List<ScoredCandidate> ranked = rankingEngine.rank(scene, rctx, candidates);

        // Session 分页去重：优先使用 Redis Session Hash，Redis 不可用或无 sessionId 时按 offset 切片分页
        List<ScoredCandidate> pageItems;
        boolean hasMore;
        if (!degraded && !sessionId.isEmpty() && userBehaviorCacheManager != null && userBehaviorCacheManager.isAvailable()) {
            try {
                Set<Long> sessionExposed;
                if (pageIndex == 0) {
                    userBehaviorCacheManager.clearSessionExposed(sessionId);
                    sessionExposed = Collections.emptySet();
                } else {
                    sessionExposed = userBehaviorCacheManager.readSessionExposed(sessionId);
                }

                List<ScoredCandidate> filtered = new ArrayList<>(ranked.size());
                for (ScoredCandidate sc : ranked) {
                    if (!sessionExposed.contains(sc.candidate().id())) {
                        filtered.add(sc);
                    }
                }
                int take = Math.min(pageSize, filtered.size());
                pageItems = filtered.subList(0, take);
                hasMore = filtered.size() > take;

                if (!pageItems.isEmpty()) {
                    List<Long> servedIds = pageItems.stream().map(sc -> sc.candidate().id()).toList();
                    userBehaviorCacheManager.recordSessionExposed(sessionId, servedIds, scenePolicyManager.resolveSessionTtl());
                }
            } catch (Exception ex) {
                log.warn("[pool-rank] Session 去重访问 Redis 失败，降级切片分页: sessionId={}, err={}",
                        sessionId, ex.getMessage());
                degraded = true;
                SliceResult slice = sliceByPage(ranked, pageIndex, pageSize);
                pageItems = slice.items();
                hasMore = slice.hasMore();
            }
        } else {
            SliceResult slice = sliceByPage(ranked, pageIndex, pageSize);
            pageItems = slice.items();
            hasMore = slice.hasMore();
        }

        List<RankedPostItemDTO> list = new ArrayList<>(pageItems.size());
        List<ScoreComponentsDTO> debugInfo = request.isDebug() ? new ArrayList<>(pageItems.size()) : null;
        for (ScoredCandidate sc : pageItems) {
            list.add(feedConverter.toRankedPostItem(sc.candidate(), sc.components().getFinalScore(), nowUnix));
            if (debugInfo != null) {
                debugInfo.add(sc.components());
            }
        }

        metrics.recordFeedRank(startNanos, scene, degraded);

        return FeedRankResponseDTO.builder()
                .scene(scene)
                .sessionId(sessionId)
                .pageIndex(pageIndex)
                .pageSize(pageSize)
                .hasMore(hasMore)
                .total(ranked.size())
                .degraded(degraded)
                .list(list)
                .debugInfo(debugInfo)
                .build();
    }

    private List<RankCandidate> loadCandidatesWithRedis(
            String scene,
            int candidateLimit,
            Map<Long, PostScenePinEntity> activePins,
            long nowUnix
    ) {
        String indexName = scenePolicyManager.invertedKeyForScene(scene);
        FeedQueryService.InvertedQueryResult inv = queryService.queryInvertedIndex(indexName, candidateLimit);
        if (inv.fromPostgres()) {
            return null;
        }
        List<Long> recalledIds = new ArrayList<>(inv.postIds());
        Set<Long> idSet = new HashSet<>(recalledIds);
        for (Long pinnedPostId : activePins.keySet()) {
            if (idSet.add(pinnedPostId)) {
                recalledIds.add(pinnedPostId);
            }
        }
        if (recalledIds.isEmpty()) {
            return Collections.emptyList();
        }

        List<DiscoverForwardIndexItemDTO> forwardItems = queryService.batchQueryDiscoverForwardIndex(recalledIds);
        List<RankCandidate> candidates = new ArrayList<>(recalledIds.size());
        for (int i = 0; i < recalledIds.size(); i++) {
            DiscoverForwardIndexItemDTO item = i < forwardItems.size() ? forwardItems.get(i) : null;
            if (item == null || !PoolRedisKeys.HASH_STATUS_ONLINE.equals(item.getStatus())) {
                continue;
            }
            long physicalId = recalledIds.get(i);
            candidates.add(fromDiscoverItem(physicalId, item, activePins.get(physicalId), nowUnix));
        }
        return candidates;
    }

    /**
     * Redis 故障降级直查 PG：{@code posts} + {@code post_statistics} + {@code tbl_post_scene_pins} + {@code tags}。
     */
    List<RankCandidate> loadCandidatesDirectlyFromPg(
            String scene,
            int candidateLimit,
            Map<Long, PostScenePinEntity> activePins,
            long nowUnix
    ) {
        if (postMapper == null) {
            return Collections.emptyList();
        }
        int audience = PoolConstants.SCENE_FEATURED.equals(scene)
                ? PoolConstants.TARGET_AUDIENCE_FEATURED
                : PoolConstants.TARGET_AUDIENCE_DISCOVER;
        List<PostEntity> posts = postMapper.findOnlineByAudience(audience, candidateLimit);
        Map<Long, PostEntity> postMap = new LinkedHashMap<>();
        if (posts != null) {
            for (PostEntity p : posts) {
                if (p != null && p.getId() != null) {
                    postMap.put(p.getId(), p);
                }
            }
        }
        List<Long> missingPinIds = new ArrayList<>();
        for (Long pinPostId : activePins.keySet()) {
            if (!postMap.containsKey(pinPostId)) {
                missingPinIds.add(pinPostId);
            }
        }
        if (!missingPinIds.isEmpty()) {
            List<PostEntity> pinnedPosts = postMapper.findByIdsDirect(missingPinIds);
            if (pinnedPosts != null) {
                for (PostEntity p : pinnedPosts) {
                    if (p != null
                            && p.getId() != null
                            && Integer.valueOf(PoolConstants.POST_STATUS_PUBLISHED).equals(p.getStatus())
                            && !Boolean.TRUE.equals(p.getIsDeleted())) {
                        postMap.put(p.getId(), p);
                    }
                }
            }
        }
        if (postMap.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> ids = new ArrayList<>(postMap.keySet());
        Map<Long, PostStatisticsEntity> statsMap = postMetadataLoader.loadStatsByPostIds(ids);
        Map<Long, List<TagEntity>> tagsMap = postMetadataLoader.loadTagsByPostIds(ids);

        List<RankCandidate> candidates = new ArrayList<>(postMap.size());
        for (PostEntity post : postMap.values()) {
            PostScenePinEntity pin = activePins.get(post.getId());
            DiscoverForwardIndexItemDTO item = postHashMapper.toDiscoverForwardItem(
                    post, tagsMap.get(post.getId()), statsMap.get(post.getId()), pin, nowUnix);
            candidates.add(fromDiscoverItem(post.getId(), item, pin, nowUnix));
        }
        return candidates;
    }

    private RankCandidate fromDiscoverItem(
            long physicalId,
            DiscoverForwardIndexItemDTO item,
            PostScenePinEntity activePin,
            long nowUnix
    ) {
        boolean pinned = "1".equals(item.getIsPinned());
        int pinType = 0;
        long pinnedAt = 0L;
        long pinExpireAt = item.getPinExpireAt();
        if (pinExpireAt > 0L && pinExpireAt <= nowUnix) {
            pinned = false;
            pinExpireAt = 0L;
        }
        if (activePin != null && activePin.getExpireAt() != null && activePin.getExpireAt() > nowUnix) {
            pinned = true;
            pinType = activePin.getPinType() != null ? activePin.getPinType() : PoolConstants.PIN_TYPE_QUALITY;
            pinnedAt = activePin.getPinnedAt() != null ? activePin.getPinnedAt() : 0L;
            pinExpireAt = activePin.getExpireAt();
        } else if (pinned) {
            pinType = PoolConstants.PIN_TYPE_QUALITY;
        }

        long bizPostId = (item.getPostId() != null && item.getPostId() > 0L) ? item.getPostId() : physicalId;
        return new RankCandidate(
                physicalId,
                bizPostId,
                item.getTitle(),
                item.getSummary(),
                item.getCover(),
                item.getCoverUrl(),
                item.getCoverType(),
                item.getPostType(),
                item.getVideoUrl(),
                item.getVideoDuration(),
                item.getAuthorName(),
                item.getSpaceName(),
                item.getTags(),
                item.getTargetAudience(),
                pinned,
                pinType,
                pinnedAt,
                pinExpireAt,
                item.getPublishTime(),
                item.getUpdatedAt(),
                item.getBaseLikeCount(),
                item.getRealLikeCount(),
                item.getValidViewUv(),
                item.getCompleteReadUv(),
                item.getExposureCount()
        );
    }

    private static SliceResult sliceByPage(List<ScoredCandidate> ranked, int pageIndex, int pageSize) {
        int offset = pageIndex * pageSize;
        if (offset >= ranked.size()) {
            return new SliceResult(Collections.emptyList(), false);
        }
        int end = Math.min(offset + pageSize, ranked.size());
        return new SliceResult(ranked.subList(offset, end), end < ranked.size());
    }

    private static int clamp(int value, int min, int max, int defaultVal) {
        if (value <= 0) {
            return defaultVal;
        }
        return Math.min(Math.max(value, min), max);
    }

    private record SliceResult(List<ScoredCandidate> items, boolean hasMore) {
    }
}
