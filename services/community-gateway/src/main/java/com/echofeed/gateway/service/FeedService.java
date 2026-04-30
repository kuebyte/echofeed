package com.echofeed.gateway.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.gateway.config.GatewayConfiguration;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.config.GatewayProperties;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.dao.GatewayRedisDao;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.interceptor.GatewayChannelContext;
import com.echofeed.gateway.manager.FeedCardAssembler;
import com.echofeed.gateway.manager.FeedRankingManager;
import com.echofeed.gateway.manager.FeedRecallManager;
import com.echofeed.gateway.metrics.GatewayMetrics;
import com.echofeed.gateway.model.ActiveScenePin;
import com.echofeed.gateway.model.FeedPage;
import com.echofeed.gateway.model.FeedQueryRequest;
import com.echofeed.gateway.model.PostProjection;
import com.echofeed.gateway.model.ScoreComponents;
import com.echofeed.gateway.model.ScoredPost;
import com.echofeed.gateway.vo.FeaturedFeedCardVO;
import com.echofeed.gateway.vo.FeedCardVO;
import com.echofeed.gateway.vo.FeedResponseVO;
import com.echofeed.gateway.vo.ScoreDebugItemVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * 多场景 Feed 推荐主链路编排服务：
 * 协调 {@link FeedRecallManager}、{@link FeedRankingManager}、{@link FeedCardAssembler} 与 {@link GatewayRedisDao}，
 * 使用 Spring 托管虚拟线程执行器执行扁平三路并发聚合（正排快照 + 用户已点击 + 用户累计曝光）。
 */
@Slf4j
@Service
public class FeedService {

    private final FeedRecallManager recallManager;
    private final FeedRankingManager rankingManager;
    private final FeedCardAssembler cardAssembler;
    private final GatewayRedisDao redisDao;
    private final GatewayDynamicConfigService dynamicConfig;
    private final GatewayProperties gatewayProperties;
    private final GatewayMetrics metrics;
    private final AsyncTaskExecutor virtualExecutor;
    private final Clock clock;

    @Autowired
    public FeedService(
            FeedRecallManager recallManager,
            FeedRankingManager rankingManager,
            FeedCardAssembler cardAssembler,
            ObjectProvider<GatewayRedisDao> redisDaoProvider,
            GatewayDynamicConfigService dynamicConfig,
            GatewayProperties gatewayProperties,
            ObjectProvider<GatewayMetrics> metricsProvider,
            @Qualifier(GatewayConfiguration.GATEWAY_VIRTUAL_EXECUTOR_BEAN) AsyncTaskExecutor virtualExecutor,
            ObjectProvider<Clock> clockProvider
    ) {
        this(
                recallManager,
                rankingManager,
                cardAssembler,
                redisDaoProvider != null ? redisDaoProvider.getIfAvailable() : null,
                dynamicConfig,
                gatewayProperties,
                metricsProvider != null ? metricsProvider.getIfAvailable(GatewayMetrics::noop) : GatewayMetrics.noop(),
                virtualExecutor,
                clockProvider != null ? clockProvider.getIfAvailable(() -> Clock.system(CommunityConstants.DEFAULT_ZONE))
                        : Clock.system(CommunityConstants.DEFAULT_ZONE)
        );
    }

    public FeedService(
            FeedRecallManager recallManager,
            FeedRankingManager rankingManager,
            FeedCardAssembler cardAssembler,
            GatewayRedisDao redisDao,
            GatewayDynamicConfigService dynamicConfig,
            GatewayProperties gatewayProperties,
            GatewayMetrics metrics,
            AsyncTaskExecutor virtualExecutor,
            Clock clock
    ) {
        this.recallManager = recallManager;
        this.rankingManager = rankingManager;
        this.cardAssembler = cardAssembler;
        this.redisDao = redisDao;
        this.dynamicConfig = dynamicConfig;
        this.gatewayProperties = gatewayProperties != null ? gatewayProperties : new GatewayProperties();
        this.metrics = metrics != null ? metrics : GatewayMetrics.noop();
        this.virtualExecutor = virtualExecutor;
        this.clock = clock != null ? clock : Clock.system(CommunityConstants.DEFAULT_ZONE);
    }

    /**
     * 校验查询参数、执行完整多场景 Feed 推荐并装配对外强类型响应 {@link FeedResponseVO}。
     */
    public FeedResponseVO getFeed(
            String rawScene,
            String rawSessionId,
            String rawPageIndex,
            String rawLimit,
            String rawPageSize,
            String rawDebug,
            UserContext viewer
    ) {
        if (viewer == null) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
        long uid = (viewer.isAuthenticated() && viewer.getUserId() != null) ? viewer.getUserId() : 0L;

        String scene = trimOrEmpty(rawScene);
        String sessionId = trimOrEmpty(rawSessionId);

        Integer pageIndex = parseOptionalInt(rawPageIndex, 0);
        Integer limitParam = parseOptionalInt(rawLimit, 0);
        Integer pageSizeWire = parseOptionalInt(rawPageSize, 0);
        Boolean debug = parseOptionalBool(rawDebug, false);
        if (pageIndex == null || limitParam == null || pageSizeWire == null || debug == null) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：请求参数格式非法", "invalid_params");
        }

        if (scene.isEmpty()) {
            scene = dynamicConfig.getDefaultScene();
        }
        if (!dynamicConfig.isValidScene(scene)) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：scene 仅支持 discover 或 featured", "invalid_params");
        }

        long serverTimestamp = Instant.now(clock).getEpochSecond();
        if (sessionId.isEmpty()) {
            sessionId = FeedCardAssembler.generateSessionId(scene, uid, serverTimestamp);
            if (sessionId.isEmpty()) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：session_id 不能为空", "invalid_params");
            }
        }
        if (sessionId.length() > CommunityConstants.MAX_SESSION_ID_LEN) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：session_id 长度不能超过 64 个字符", "invalid_params");
        }
        if (pageIndex < 0 || pageIndex > 100) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：page_index 取值范围 [0, 100]", "invalid_params");
        }

        int pageSize = limitParam > 0 ? limitParam : pageSizeWire;
        int defaultSize = dynamicConfig.getFeedPageSizeDefault(scene);
        int maxSize = dynamicConfig.getFeedPageSizeMax(scene);
        if (pageSize <= 0) {
            pageSize = defaultSize;
        }
        if (pageSize > maxSize) {
            pageSize = maxSize;
        }

        FeedQueryRequest queryReq = new FeedQueryRequest(
                scene,
                sessionId,
                pageIndex,
                pageSize,
                CommunityConstants.communityTypeFromScene(scene),
                debug
        );
        FeedPage page = getFeedPage(queryReq, uid > 0L ? uid : null);
        List<FeedCardVO> cards = new ArrayList<>(page.list());

        if (CommunityConstants.SCENE_FEATURED.equals(scene)) {
            FeedCardAssembler.applyChannelCommentsCapability(cards, GatewayChannelContext.isCommentsEnabled());
        }

        Instant now = Instant.ofEpochSecond(serverTimestamp);
        List<?> listData = cards;
        if (!dynamicConfig.isDisableScenePolicy()) {
            if (CommunityConstants.SCENE_FEATURED.equals(scene)) {
                String webBaseUrl = gatewayProperties.normalizedWebBaseUrl();
                List<FeaturedFeedCardVO> formatted = new ArrayList<>(cards.size());
                for (FeedCardVO card : cards) {
                    formatted.add(cardAssembler.formatFeaturedCard(card, now, webBaseUrl));
                }
                listData = formatted;
            } else {
                List<FeedCardVO> formatted = new ArrayList<>(cards.size());
                for (FeedCardVO card : cards) {
                    formatted.add(cardAssembler.formatDiscoverCard(card));
                }
                listData = formatted;
            }
        }

        List<ScoreDebugItemVO> debugInfo = null;
        if (debug && page.candidates() != null && !page.candidates().isEmpty()) {
            debugInfo = buildDebugInfo(page.candidates(), page.userPostExposures());
        }
        return new FeedResponseVO(listData, page.hasMore(), page.sessionId(), debugInfo);
    }

    /**
     * 执行完整 6 步 Feed 推荐聚合管线并返回内部聚合页模型 {@link FeedPage}。
     */
    public FeedPage getFeedPage(FeedQueryRequest req, Long userId) {
        if (req == null || req.pageSize() <= 0) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "page_size must be positive", "invalid_params");
        }
        String scene = (req.scene() != null && !req.scene().isBlank())
                ? req.scene() : CommunityConstants.SCENE_DISCOVER;
        long uid = (userId != null && userId > 0L) ? userId : 0L;
        Instant startedAt = Instant.now(clock);
        boolean ok = false;
        try {
            // 1. 加载多场景活跃置顶元数据（discover 启用 pin_v2 时）
            boolean pinPolicyApplied = false;
            List<ActiveScenePin> activePins = List.of();
            if (CommunityConstants.SCENE_DISCOVER.equals(scene) && dynamicConfig.isPinV2Enabled()) {
                FeedRecallManager.PinLoadOutcome pinOutcome = recallManager.loadScenePins(scene);
                if (pinOutcome.authoritative()) {
                    pinPolicyApplied = true;
                    activePins = pinOutcome.pins();
                }
            }

            // 2. 倒排召回（Caffeine L1 缓存 + pool 故障降级 post/all + 多路 RRF 融合）
            List<Long> recalledIds = recallManager.runRecall(scene, dynamicConfig.getFeedRecallLimit());
            metrics.recordFeedRecallSize(scene, recalledIds.size());
            if (recalledIds.isEmpty() && activePins.isEmpty()) {
                ok = true;
                return new FeedPage(List.of(), false, req.sessionId(), List.of(), Map.of());
            }

            // 3. 会话已曝光粗排去重（纯 Set<Long>，Redis 不可用时降级为空集合）
            Set<Long> exposedIds = readSessionExposedGracefully(req.sessionId());
            List<Long> filteredIds = rankingManager.filterExposed(recalledIds, exposedIds);
            if (filteredIds.isEmpty() && activePins.isEmpty()) {
                ok = true;
                return new FeedPage(List.of(), false, req.sessionId(), List.of(), Map.of());
            }

            // 4. 扁平三路并发聚合正排投影、用户已点击集合与用户累计曝光次数
            long fetchStart = System.currentTimeMillis();
            FetchDataOutcome fetched = fetchDataConcurrently(scene, uid, filteredIds);
            metrics.recordFeedStep(scene, "fetch_data", System.currentTimeMillis() - fetchStart);

            List<PostProjection> onlinePosts = new ArrayList<>(fetched.posts().size());
            for (PostProjection p : fetched.posts()) {
                if (p != null && p.getId() > 0L && p.isOnline()) {
                    onlinePosts.add(p);
                }
            }

            Instant now = Instant.now(clock);
            ActiveScenePin strongPin = null;
            if (pinPolicyApplied) {
                FeedRankingManager.PinMergeResult merged = rankingManager.mergeDiscoverPins(onlinePosts, activePins, now);
                onlinePosts = merged.regularPosts();
                strongPin = merged.strongPin();
            }

            // 5. 解析强置顶权威投影 + 精排打分与稳定决胜排序
            PostProjection strongProjection = null;
            if (req.pageIndex() == 0 && strongPin != null) {
                strongProjection = cardAssembler.resolveStrongProjection(scene, strongPin, uid > 0L ? uid : null);
            }

            List<ScoredPost> ranked = rankingManager.rank(
                    scene, now, onlinePosts, fetched.readIds(), fetched.noClickIds(), dynamicConfig.getScoringWeights());

            int initialEnd = Math.min(req.pageSize(), ranked.size());
            List<ScoredPost> initialPage = ranked.subList(0, initialEnd);
            boolean hasMore = ranked.size() > initialEnd;

            if (initialPage.isEmpty() && strongProjection == null) {
                ok = true;
                return new FeedPage(List.of(), false, req.sessionId(), List.of(), Map.of());
            }

            // 6. 权威详情回填、匿名与场景安全过滤、强置顶插队及会话曝光写入
            long projectStart = System.currentTimeMillis();
            List<FeedCardVO> cards;
            List<ScoredPost> scored;
            boolean requiresIdentity = CommunityConstants.SCENE_DISCOVER.equals(scene);
            if (requiresIdentity) {
                int limit = strongProjection != null ? Math.max(req.pageSize() - 1, 0) : req.pageSize();
                FeedCardAssembler.VisiblePageOutcome visible = cardAssembler.projectVisiblePage(
                        scene, req.pageSize(), limit, ranked, uid > 0L ? uid : null, now);
                cards = new ArrayList<>(visible.cards());
                scored = new ArrayList<>(visible.scored());
                hasMore = visible.hasMore();
                if (!cards.isEmpty()) {
                    recordExposureBestEffort(req.sessionId(), extractScoredIds(scored), scene);
                }
            } else {
                List<ScoredPost> candidates = initialPage;
                if (strongProjection != null) {
                    int regularLimit = Math.max(req.pageSize() - 1, 0);
                    if (candidates.size() > regularLimit) {
                        candidates = candidates.subList(0, regularLimit);
                        hasMore = true;
                    }
                }
                FeedCardAssembler.ProjectOutcome projected = cardAssembler.projectCandidates(
                        scene, candidates, CommunityConstants.communityTypeFromScene(scene), uid > 0L ? uid : null, now);
                cards = new ArrayList<>(projected.cards());
                scored = new ArrayList<>(projected.scored());
                if (!cards.isEmpty()) {
                    recordExposureBestEffort(req.sessionId(), extractCardIds(cards), scene);
                }
            }

            if (strongProjection != null) {
                FeedCardVO strongCard = cardAssembler.toFeedCard(strongProjection, scene, now);
                if (CommunityConstants.SCENE_FEATURED.equals(scene)) {
                    strongCard.setDisplayLikeCount(strongProjection.getRealLikeCount());
                }
                cards.add(0, strongCard);
                scored.add(0, new ScoredPost(strongProjection, ScoreComponents.zero()));
                recordExposureBestEffort(req.sessionId(), List.of(strongProjection.getId()), scene);
            }
            metrics.recordFeedStep(scene, "project_and_record", System.currentTimeMillis() - projectStart);

            Map<Long, Integer> userExposures = Collections.emptyMap();
            List<ScoredPost> debugCandidates = Collections.emptyList();
            if (req.debug()) {
                debugCandidates = scored;
                if (uid > 0L && redisDao != null) {
                    try {
                        userExposures = redisDao.readUserPostExposures(uid);
                    } catch (Exception ex) {
                        log.warn("debug 读取用户曝光数失败 uid={} err={}", uid, ex.getMessage());
                    }
                }
            }

            ok = true;
            return new FeedPage(cards, hasMore, req.sessionId(), debugCandidates, userExposures);
        } finally {
            long elapsed = Duration.between(startedAt, Instant.now(clock)).toMillis();
            metrics.recordFeedGet(scene, elapsed, ok);
        }
    }

    /**
     * 基于 Spring 托管虚拟线程执行器（挂载 ContextPropagatingTaskDecorator）执行扁平三路并发聚合，
     * 彻底消除对用户已点击集合的重复并发拉取。
     */
    private FetchDataOutcome fetchDataConcurrently(String scene, long uid, List<Long> filteredIds) {
        int communityType = CommunityConstants.communityTypeFromScene(scene);
        Long userIdObj = uid > 0L ? uid : null;

        CompletableFuture<List<PostProjection>> postsFuture = CompletableFuture.supplyAsync(
                () -> recallManager.batchReadPostsWithFallback(filteredIds, communityType, userIdObj),
                virtualExecutor
        );

        CompletableFuture<Set<Long>> clickedFuture;
        CompletableFuture<Map<Long, Integer>> exposureFuture;
        if (uid > 0L) {
            clickedFuture = CompletableFuture.supplyAsync(
                    () -> recallManager.readUserClickedGracefully(uid), virtualExecutor);
            exposureFuture = CompletableFuture.supplyAsync(
                    () -> recallManager.readUserExposuresGracefully(uid, filteredIds), virtualExecutor);
        } else {
            clickedFuture = CompletableFuture.completedFuture(Collections.emptySet());
            exposureFuture = CompletableFuture.completedFuture(Collections.emptyMap());
        }

        try {
            List<PostProjection> posts = postsFuture.join();
            Set<Long> readIds = clickedFuture.join();
            Map<Long, Integer> exposures = exposureFuture.join();
            Set<Long> noClickIds = rankingManager.computeNoClickSet(
                    exposures, readIds, dynamicConfig.getNoClickExposureThreshold());
            return new FetchDataOutcome(posts, readIds, noClickIds);
        } catch (CompletionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof BusinessException be) {
                throw be;
            }
            throw new BusinessException(GatewayErrorCode.REDIS_UNAVAILABLE,
                    "fetch feed data failed: " + (cause != null ? cause.getMessage() : ex.getMessage()),
                    "redis_unavailable", cause);
        }
    }

    private Set<Long> readSessionExposedGracefully(String sessionId) {
        if (redisDao == null || sessionId == null || sessionId.isBlank()) {
            return Collections.emptySet();
        }
        try {
            return redisDao.readSessionExposed(sessionId);
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == GatewayErrorCode.REDIS_UNAVAILABLE
                    || "redis_unavailable".equals(ex.getReason())) {
                log.warn("读取会话去重集合降级 session={} err={}", sessionId, ex.getMessage());
                return Collections.emptySet();
            }
            throw ex;
        }
    }

    private void recordExposureBestEffort(String sessionId, List<Long> ids, String scene) {
        if (redisDao == null || sessionId == null || sessionId.isBlank() || ids == null || ids.isEmpty()) {
            return;
        }
        try {
            redisDao.writeSessionExposure(sessionId, ids, true, dynamicConfig.getSessionIdleTtl());
        } catch (Exception ex) {
            log.warn("写入 Feed 会话曝光失败（best-effort 忽略）session={} err={}", sessionId, ex.getMessage());
            metrics.recordFeedWriteExposureFail(scene);
        }
    }

    private static List<ScoreDebugItemVO> buildDebugInfo(
            List<ScoredPost> candidates,
            Map<Long, Integer> userPostExposures
    ) {
        Map<Long, Integer> exposures = userPostExposures != null ? userPostExposures : Map.of();
        List<ScoreDebugItemVO> items = new ArrayList<>(candidates.size());
        for (ScoredPost sp : candidates) {
            ScoreComponents c = sp.components();
            items.add(new ScoreDebugItemVO(
                    sp.post().getId(),
                    c.finalScore(),
                    c.base(),
                    c.pinBonus(),
                    c.recentBonus(),
                    c.noClickPenalty(),
                    c.readPenalty(),
                    c.qualityRecall(),
                    sp.post().getPublishTime(),
                    sp.post().getPinExpireAt(),
                    sp.post().getValidView(),
                    sp.post().getRealLikeCount(),
                    sp.post().getFinishReadCount(),
                    exposures.getOrDefault(sp.post().getId(), 0),
                    sp.post().getUv(),
                    sp.post().getContentSource()
            ));
        }
        return items;
    }

    private static List<Long> extractScoredIds(List<ScoredPost> scored) {
        List<Long> ids = new ArrayList<>(scored.size());
        for (ScoredPost sp : scored) {
            ids.add(sp.post().getId());
        }
        return ids;
    }

    private static List<Long> extractCardIds(List<FeedCardVO> cards) {
        List<Long> ids = new ArrayList<>(cards.size());
        for (FeedCardVO c : cards) {
            ids.add(c.getId());
        }
        return ids;
    }

    private static String trimOrEmpty(String raw) {
        return raw != null ? raw.trim() : "";
    }

    private static Integer parseOptionalInt(String raw, int defaultValue) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Boolean parseOptionalBool(String raw, boolean defaultValue) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        String s = raw.trim().toLowerCase();
        return switch (s) {
            case "true", "1", "t" -> Boolean.TRUE;
            case "false", "0", "f" -> Boolean.FALSE;
            default -> null;
        };
    }

    private record FetchDataOutcome(
            List<PostProjection> posts,
            Set<Long> readIds,
            Set<Long> noClickIds
    ) {
    }
}
