package com.echofeed.pool.service;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.PostStatsDelta;
import com.echofeed.pool.manager.ForwardIndexCacheManager;
import com.echofeed.pool.manager.ForwardIndexCacheManager.HashFieldEntry;
import com.echofeed.pool.manager.ForwardIndexCacheManager.HashIncrEntry;
import com.echofeed.pool.manager.PoolScenePolicyManager;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.UserBehaviorCacheManager;
import com.echofeed.pool.manager.UserBehaviorCacheManager.BrowseDurationWriteEntry;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.TrackEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Kafka {@code community.track.events} 社区行为埋点批聚合与持久化处理器。
 * <p>
 * <ul>
 *     <li>通过 {@link PostMetadataLoader#incrementPostStatistics} 分块执行防外键毒丸 XML 批量 UPSERT；</li>
 *     <li>基于 {@link UserBehaviorCacheManager} 执行 {@code HSETNX} 永久去重，PG 失败时自动 {@code HDEL} 回滚；</li>
 *     <li>通过 {@link ForwardIndexCacheManager} 与 {@link UserBehaviorCacheManager} 外置 Lua {@code evalSha} Pipeline
 *     批量回写正排计数、原子钳制点赞增量与当日浏览时长（消除 2N RTT）。</li>
 * </ul>
 */
@Slf4j
@Service
@ConditionalOnPoolRole(PoolRole.REPORT_CONSUMER)
@RequiredArgsConstructor
public class ReportEventProcessor {

    private final ForwardIndexCacheManager forwardIndexCacheManager;
    private final UserBehaviorCacheManager userBehaviorCacheManager;
    private final PostMetadataLoader postMetadataLoader;
    private final PoolScenePolicyManager scenePolicyManager;
    private final PoolMetrics metrics;
    private Clock clock = Clock.systemUTC();

    /**
     * 覆写时钟（仅供时间窗边界单测使用）。
     */
    public void setClock(Clock clock) {
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    /**
     * 处理一批已完成强类型反序列化的社区行为埋点事件；
     * 仅当 PG 防毒丸统计写入失败时回滚本批去重标记并抛异常，触发 Spring Kafka 指数退避重试与死信兜底。
     */
    public void processEvents(List<TrackEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }

        BatchAggregate agg = aggregateBatch(events);

        // 1. 顺序不变量：先通过防外键毒丸分块 XML 批量写入 PG post_statistics
        if (!agg.counters.isEmpty()) {
            try {
                postMetadataLoader.incrementPostStatistics(agg.counters);
            } catch (Exception ex) {
                log.error("[pool-report] PG 批量累加 post_statistics 失败，回滚本批去重标记并拒绝提交 offset: posts={}, err={}",
                        agg.counters.keySet(), ex.getMessage());
                rollbackDedup(agg);
                throw new IllegalStateException("report consumer: increment counters failed: " + ex.getMessage(), ex);
            }
        }

        // 2. PG 计数成功后再守卫式回写 Redis（Redis 写失败仅告警，不阻断 offset 提交）
        if (forwardIndexCacheManager != null && forwardIndexCacheManager.isAvailable()) {
            flushRedis(agg);
        }
    }

    private BatchAggregate aggregateBatch(List<TrackEvent> events) {
        BatchAggregate agg = new BatchAggregate();

        for (TrackEvent evt : events) {
            if (evt == null) {
                continue;
            }
            String scene = evt.resolveScene();
            if (!scenePolicyManager.isValidScene(scene)) {
                metrics.recordReportDrop("unknown_scene", "unknown");
                continue;
            }

            String eventName = evt.getEvent() != null ? evt.getEvent().trim() : "";
            switch (eventName) {
                case PoolConstants.REPORT_EVENT_PAGE_VIEW -> handlePageView(evt, scene, agg);
                case PoolConstants.REPORT_EVENT_POST_EXPOSURE -> handlePostExposure(evt, scene, agg);
                case PoolConstants.REPORT_EVENT_POST_CLICK -> handlePostClick(evt, scene, agg);
                case PoolConstants.REPORT_EVENT_POST_VIEW -> handleDedupEvent(evt, scene, agg, PoolConstants.DEDUP_EVENT_VIEW);
                case PoolConstants.REPORT_EVENT_POST_FINISH_READ -> handleDedupEvent(evt, scene, agg, PoolConstants.DEDUP_EVENT_FINISH_READ);
                case PoolConstants.REPORT_EVENT_POST_LIKE -> handlePostLike(evt, scene, agg);
                case PoolConstants.REPORT_EVENT_POST_STAY, PoolConstants.REPORT_EVENT_POST_STAY_LEGACY -> handlePostStay(evt, scene, agg);
                case PoolConstants.REPORT_EVENT_CLICK_CREATE_POST, PoolConstants.REPORT_EVENT_SUBMIT_CREATE_POST ->
                        metrics.recordReportDrop("configured_drop", scene);
                default -> {
                    metrics.recordReportDrop("unknown_event", scene);
                    continue;
                }
            }
            metrics.recordReportEvent(eventName, scene);
        }

        applyUserDedup(agg);
        return agg;
    }

    private void handlePageView(TrackEvent evt, String scene, BatchAggregate agg) {
        long postId = evt.resolvePostId();
        if (postId > 0L) {
            agg.ensureDelta(postId).addPageView(1L);
        } else {
            agg.scenePageViews.merge(scene, 1L, Long::sum);
        }
    }

    private void handlePostExposure(TrackEvent evt, String scene, BatchAggregate agg) {
        long postId = evt.resolvePostId();
        if (postId <= 0L) {
            metrics.recordReportDrop("invalid_post_id", scene);
            return;
        }
        agg.ensureDelta(postId).addExposure(1L);
        long userId = evt.resolveUserId();
        if (userId > 0L) {
            agg.exposures.merge(new PostUserKey(postId, userId), 1L, Long::sum);
        }
    }

    private void handlePostClick(TrackEvent evt, String scene, BatchAggregate agg) {
        long postId = evt.resolvePostId();
        if (postId <= 0L) {
            metrics.recordReportDrop("invalid_post_id", scene);
            return;
        }
        long userId = evt.resolveUserId();
        if (userId <= 0L) {
            metrics.recordReportDrop("missing_user_id", scene);
            return;
        }
        agg.clicks.add(new PostUserKey(postId, userId));
    }

    private void handleDedupEvent(TrackEvent evt, String scene, BatchAggregate agg, String dedupEvent) {
        long postId = evt.resolvePostId();
        if (postId <= 0L) {
            metrics.recordReportDrop("invalid_post_id", scene);
            return;
        }
        long userId = evt.resolveUserId();
        if (userId <= 0L) {
            metrics.recordReportDrop("missing_user_id", scene);
            return;
        }
        agg.pendingDedup.add(new PendingDedupEvent(dedupEvent, postId, userId));
    }

    private void handlePostLike(TrackEvent evt, String scene, BatchAggregate agg) {
        if (!scenePolicyManager.isSyncLikeFromTrackEnabled(scene)) {
            metrics.recordReportDrop("configured_drop", scene);
            return;
        }
        long postId = evt.resolvePostId();
        if (postId <= 0L) {
            metrics.recordReportDrop("invalid_post_id", scene);
            return;
        }
        String action = (evt.getProperties() != null && evt.getProperties().getAction() != null)
                ? evt.getProperties().getAction().trim().toLowerCase(Locale.ROOT)
                : "";
        if ("like".equals(action)) {
            agg.trackLikes.merge(postId, 1, Integer::sum);
        } else if ("unlike".equals(action)) {
            agg.trackLikes.merge(postId, -1, Integer::sum);
        } else {
            metrics.recordReportDrop("unknown_action", scene);
        }
    }

    private void handlePostStay(TrackEvent evt, String scene, BatchAggregate agg) {
        if (!scenePolicyManager.isBrowseDurationEnabled(scene)) {
            metrics.recordReportDrop("configured_drop", scene);
            return;
        }
        long userId = evt.resolveUserId();
        if (userId <= 0L) {
            metrics.recordReportDrop("missing_user_id", scene);
            return;
        }
        long seconds = evt.resolveDurationSeconds();
        if (seconds <= 0L) {
            metrics.recordReportDrop("duration_invalid", scene);
            return;
        }
        Instant receivedAt = Instant.now(clock);
        int minutesFromMidnight = BrowseTimeUtils.minutesFromMidnightCst(receivedAt);
        if (scenePolicyManager.isSceneBrowseInControlWindow(scene, minutesFromMidnight)) {
            metrics.recordReportDrop("control_window", scene);
            log.debug("[pool-report] 停留时长命中静默时间窗被丢弃: scene={}, userId={}, seconds={}", scene, userId, seconds);
            return;
        }
        String dateKey = BrowseTimeUtils.browseDurationDateKey(receivedAt);
        agg.userBrowse.merge(new BrowseDurationKey(scene, userId, dateKey), seconds, Long::sum);
    }

    private void applyUserDedup(BatchAggregate agg) {
        if (agg.pendingDedup.isEmpty()) {
            return;
        }
        if (userBehaviorCacheManager == null || !userBehaviorCacheManager.isAvailable()) {
            for (PendingDedupEvent p : agg.pendingDedup) {
                applyDedupHit(agg, p);
            }
            return;
        }

        List<HashFieldEntry> entries = new ArrayList<>(agg.pendingDedup.size());
        for (PendingDedupEvent p : agg.pendingDedup) {
            entries.add(new HashFieldEntry(PoolRedisKeys.dedupKey(p.event(), p.userId()), Long.toString(p.postId()), "1"));
        }

        List<Boolean> results;
        try {
            results = userBehaviorCacheManager.batchHSetNx(entries);
        } catch (Exception ex) {
            log.warn("[pool-report] Redis 去重 Pipeline 异常，降级全量计入: pending={}, err={}",
                    agg.pendingDedup.size(), ex.getMessage());
            for (PendingDedupEvent p : agg.pendingDedup) {
                applyDedupHit(agg, p);
            }
            return;
        }

        for (int i = 0; i < agg.pendingDedup.size(); i++) {
            PendingDedupEvent p = agg.pendingDedup.get(i);
            boolean firstSeen = i < results.size() && Boolean.TRUE.equals(results.get(i));
            if (firstSeen) {
                applyDedupHit(agg, p);
                agg.dedupMarks.add(p);
                metrics.recordDedup(p.event(), true);
            } else {
                metrics.recordDedup(p.event(), false);
            }
        }
    }

    private void applyDedupHit(BatchAggregate agg, PendingDedupEvent p) {
        PostStatsDelta delta = agg.ensureDelta(p.postId());
        if (PoolConstants.DEDUP_EVENT_VIEW.equals(p.event())) {
            delta.addValidView(1L);
        } else if (PoolConstants.DEDUP_EVENT_FINISH_READ.equals(p.event())) {
            delta.addFinishRead(1L);
        }
    }

    private void rollbackDedup(BatchAggregate agg) {
        if (userBehaviorCacheManager == null || !userBehaviorCacheManager.isAvailable() || agg.dedupMarks.isEmpty()) {
            return;
        }
        List<HashFieldEntry> entries = new ArrayList<>(agg.dedupMarks.size());
        for (PendingDedupEvent p : agg.dedupMarks) {
            entries.add(new HashFieldEntry(PoolRedisKeys.dedupKey(p.event(), p.userId()), Long.toString(p.postId()), "1"));
        }
        try {
            userBehaviorCacheManager.batchHDel(entries);
        } catch (Exception ex) {
            log.error("[pool-report] 回滚去重标记失败: marks={}, err={}", agg.dedupMarks.size(), ex.getMessage());
        }
    }

    private void flushRedis(BatchAggregate agg) {
        Set<Long> alivePostIds = Set.of();
        if (!agg.counters.isEmpty()) {
            try {
                alivePostIds = forwardIndexCacheManager.batchExistingPostIds(
                        agg.counters.keySet(), PoolRedisKeys.FIELD_STATUS);
            } catch (Exception ex) {
                log.error("[pool-report] 探测正排 Hash 基线失败: err={}", ex.getMessage());
                alivePostIds = Set.of();
            }
        }

        List<HashIncrEntry> increments = new ArrayList<>();
        List<HashFieldEntry> sets = new ArrayList<>();

        for (Map.Entry<Long, PostStatsDelta> entry : agg.counters.entrySet()) {
            long postId = entry.getKey();
            if (!alivePostIds.contains(postId)) {
                continue;
            }
            String hashKey = PoolRedisKeys.postHashKey(postId);
            PostStatsDelta delta = entry.getValue();
            if (delta.getValidViewDelta() > 0L) {
                increments.add(new HashIncrEntry(hashKey, PoolRedisKeys.FIELD_VALID_VIEW_COUNT, delta.getValidViewDelta()));
            }
            if (delta.getFinishReadDelta() > 0L) {
                increments.add(new HashIncrEntry(hashKey, PoolRedisKeys.FIELD_FINISH_READ_COUNT, delta.getFinishReadDelta()));
            }
            if (delta.getExposureCountDelta() > 0L) {
                increments.add(new HashIncrEntry(hashKey, PoolRedisKeys.FIELD_EXPOSURE_COUNT, delta.getExposureCountDelta()));
            }
            if (delta.getPageViewDelta() > 0L) {
                increments.add(new HashIncrEntry(hashKey, PoolRedisKeys.FIELD_PAGE_VIEW_COUNT, delta.getPageViewDelta()));
            }
        }

        // 频道/首页级 PV 写入 community:post:0（总计与分场景明细）
        if (!agg.scenePageViews.isEmpty()) {
            long totalPv = 0L;
            String aggKey = PoolRedisKeys.postHashKey(PoolRedisKeys.PAGE_VIEW_AGGREGATE_POST_ID);
            for (Map.Entry<String, Long> entry : agg.scenePageViews.entrySet()) {
                long delta = entry.getValue();
                if (delta <= 0L) {
                    continue;
                }
                totalPv += delta;
                increments.add(new HashIncrEntry(aggKey, PoolRedisKeys.FIELD_PAGE_VIEW_COUNT + ":" + entry.getKey(), delta));
            }
            if (totalPv > 0L) {
                increments.add(new HashIncrEntry(aggKey, PoolRedisKeys.FIELD_PAGE_VIEW_COUNT, totalPv));
            }
        }

        for (Map.Entry<PostUserKey, Long> entry : agg.exposures.entrySet()) {
            PostUserKey key = entry.getKey();
            increments.add(new HashIncrEntry(PoolRedisKeys.exposureKey(key.userId()), Long.toString(key.postId()), entry.getValue()));
        }
        for (PostUserKey click : agg.clicks) {
            sets.add(new HashFieldEntry(PoolRedisKeys.clickKey(click.userId()), Long.toString(click.postId()), "1"));
        }

        if (!increments.isEmpty() || !sets.isEmpty()) {
            try {
                forwardIndexCacheManager.flushReportStats(increments, sets);
            } catch (Exception ex) {
                log.error("[pool-report] 回写 Redis 行为统计 Pipeline 失败: err={}", ex.getMessage());
                return;
            }
        }

        if (!agg.trackLikes.isEmpty()) {
            try {
                forwardIndexCacheManager.flushTrackLikes(agg.trackLikes);
            } catch (Exception ex) {
                log.error("[pool-report] 回写埋点点赞增量失败: err={}", ex.getMessage());
            }
        }
        if (!agg.userBrowse.isEmpty() && userBehaviorCacheManager != null && userBehaviorCacheManager.isAvailable()) {
            Instant now = Instant.now(clock);
            long midnightUnix = BrowseTimeUtils.nextMidnightCst(now).getEpochSecond();
            long nowUnix = now.getEpochSecond();
            List<BrowseDurationWriteEntry> browseEntries = new ArrayList<>(agg.userBrowse.size());
            for (Map.Entry<BrowseDurationKey, Long> entry : agg.userBrowse.entrySet()) {
                BrowseDurationKey key = entry.getKey();
                browseEntries.add(new BrowseDurationWriteEntry(
                        PoolRedisKeys.browseDurationKey(key.scene(), key.userId(), key.dateKey()),
                        entry.getValue(),
                        midnightUnix,
                        PoolRedisKeys.browseDurationTsKey(key.scene(), key.userId(), key.dateKey()),
                        nowUnix
                ));
            }
            try {
                userBehaviorCacheManager.batchIncrBrowseDurationAndTs(browseEntries);
            } catch (Exception ex) {
                log.warn("[pool-report] 批量累加当日浏览时长 Pipeline 失败: count={}, err={}",
                        browseEntries.size(), ex.getMessage());
            }
        }
    }

    record PostUserKey(long postId, long userId) {
    }

    record BrowseDurationKey(String scene, long userId, String dateKey) {
    }

    record PendingDedupEvent(String event, long postId, long userId) {
    }

    static class BatchAggregate {
        final Map<Long, PostStatsDelta> counters = new LinkedHashMap<>();
        final Map<String, Long> scenePageViews = new LinkedHashMap<>();
        final List<PendingDedupEvent> pendingDedup = new ArrayList<>();
        final List<PendingDedupEvent> dedupMarks = new ArrayList<>();
        final Map<PostUserKey, Long> exposures = new LinkedHashMap<>();
        final Set<PostUserKey> clicks = new LinkedHashSet<>();
        final Map<Long, Integer> trackLikes = new LinkedHashMap<>();
        final Map<BrowseDurationKey, Long> userBrowse = new LinkedHashMap<>();

        PostStatsDelta ensureDelta(long postId) {
            return counters.computeIfAbsent(postId, k -> new PostStatsDelta());
        }
    }
}
