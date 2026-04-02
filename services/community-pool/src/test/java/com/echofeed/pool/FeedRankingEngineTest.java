package com.echofeed.pool;

import com.echofeed.pool.config.PoolDynamicConfig.RankingDynamicConfig;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.service.FeedRankingEngine;
import com.echofeed.pool.service.FeedRankingEngine.RankCandidate;
import com.echofeed.pool.service.FeedRankingEngine.RankingContext;
import com.echofeed.pool.service.FeedRankingEngine.ScoredCandidate;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * 验证多因子排序打分引擎：强置顶/优质置顶、新帖时效（基于 {@code recentBoostCapHr}）、曝光未点降权（阈值 3 次 -80）、
 * 已读沉底（-500）、优质老帖回捞、精选频道排序及动态权重热更新生效。
 */
class FeedRankingEngineTest {

    private final FeedRankingEngine engine = new FeedRankingEngine();
    private static final long NOW = 1_750_000_000L;

    @Test
    void shouldApplyPinBonusNoClickPenaltyAndReadSinkInDiscover() {
        RankingDynamicConfig weights = new RankingDynamicConfig();

        RankCandidate strongPinned = candidate(1L, NOW - 72 * 3600, NOW - 72 * 3600, true, PoolConstants.PIN_TYPE_STRONG, NOW - 10, NOW + 3600, 0, 0, 0);
        RankCandidate qualityPinned = candidate(2L, NOW - 48 * 3600, NOW - 48 * 3600, true, PoolConstants.PIN_TYPE_QUALITY, NOW - 20, NOW + 3600, 0, 0, 0);
        RankCandidate freshNormal = candidate(3L, NOW - 3600, NOW - 3600, false, 0, 0, 0, 0, 0, 0);
        RankCandidate freshNoClick = candidate(4L, NOW - 1800, NOW - 1800, false, 0, 0, 0, 0, 0, 0);
        RankCandidate freshClicked = candidate(5L, NOW - 600, NOW - 600, false, 0, 0, 0, 0, 0, 0);

        RankingContext ctx = new RankingContext(
                NOW,
                weights,
                Set.of(5L),
                Map.of(3L, 2L, 4L, 3L, 5L, 5L)
        );

        List<ScoredCandidate> ranked = engine.rank(
                PoolConstants.SCENE_DISCOVER,
                ctx,
                List.of(freshClicked, freshNoClick, freshNormal, qualityPinned, strongPinned)
        );

        assertThat(ranked).extracting(sc -> sc.candidate().id())
                .containsExactly(1L, 2L, 3L, 4L, 5L);

        // 优质置顶：base(50) + pin_bonus(200) = 250
        ScoredCandidate qPin = ranked.get(1);
        assertThat(qPin.components().getPinBonus()).isEqualTo(200);
        assertThat(qPin.components().getFinalScore()).isCloseTo(250.0, within(1e-6));

        // 正常新帖：base(50) + recent_bonus(100) = 150
        ScoredCandidate normal = ranked.get(2);
        assertThat(normal.components().getNoClickPenalty()).isZero();
        assertThat(normal.components().getFinalScore()).isCloseTo(150.0, within(1e-6));

        // 曝光3次未点击新帖：base(50) + recent_bonus(100) + no_click(-80) = 70
        ScoredCandidate noClick = ranked.get(3);
        assertThat(noClick.components().getNoClickPenalty()).isEqualTo(-80);
        assertThat(noClick.components().getFinalScore()).isCloseTo(70.0, within(1e-6));

        // 已读新帖：base(50) + recent_bonus(100) + read_penalty(-500) = -350
        ScoredCandidate clicked = ranked.get(4);
        assertThat(clicked.components().getReadPenalty()).isEqualTo(-500);
        assertThat(clicked.components().getNoClickPenalty()).isZero();
        assertThat(clicked.components().getFinalScore()).isCloseTo(-350.0, within(1e-6));
    }

    @Test
    void shouldBoostHighQualityMidAndLongTermPostsAndIgnoreExpiredPin() {
        RankingDynamicConfig weights = new RankingDynamicConfig();

        RankCandidate midQuality = candidate(10L, NOW - 48 * 3600, NOW - 48 * 3600, false, 0, 0, 0, 20, 40, 32);
        RankCandidate longQuality = candidate(11L, NOW - 200 * 3600, NOW - 200 * 3600, false, 0, 0, 0, 20, 40, 32);
        RankCandidate expiredPin = candidate(12L, NOW - 48 * 3600, NOW - 48 * 3600, true, PoolConstants.PIN_TYPE_QUALITY, NOW - 1000, NOW - 10, 0, 5, 0);

        RankingContext ctx = new RankingContext(NOW, weights, Set.of(), Map.of());
        List<ScoredCandidate> ranked = engine.rank(PoolConstants.SCENE_DISCOVER, ctx, List.of(expiredPin, longQuality, midQuality));

        assertThat(ranked).extracting(sc -> sc.candidate().id()).containsExactly(10L, 11L, 12L);
        assertThat(ranked.get(0).components().getQualityRecall()).isCloseTo(49.7, within(1e-6));
        assertThat(ranked.get(1).components().getQualityRecall()).isCloseTo(14.2, within(1e-6));
        assertThat(ranked.get(2).components().getPinBonus()).isZero();
    }

    @Test
    void shouldRespectHotReloadedWeightsRecentBoostCapHrAndFeaturedSortOrder() {
        RankingDynamicConfig hotWeights = new RankingDynamicConfig();
        hotWeights.setNoClickExposureThreshold(5);
        hotWeights.setRecentBoostCapHr(12);
        hotWeights.setPinEffectiveHr(48);

        // 发布 18 小时：超出 recentBoostCapHr(12h)，不应获得 recentBonus（即使 pinEffectiveHr=48h）
        RankCandidate age18h = candidate(100L, NOW - 18 * 3600, NOW - 18 * 3600, false, 0, 0, 0, 0, 0, 0);
        RankCandidate p1 = candidate(101L, NOW - 100, NOW - 100, false, 0, 0, 0, 5, 0, 0);
        RankCandidate p2 = candidate(102L, NOW - 200, NOW - 200, false, 0, 0, 0, 50, 0, 0);

        List<ScoredCandidate> discoverRanked = engine.rank(
                PoolConstants.SCENE_DISCOVER,
                new RankingContext(NOW, hotWeights, Set.of(), Map.of(101L, 3L)),
                List.of(age18h, p2, p1)
        );
        assertThat(discoverRanked.get(0).candidate().id()).isEqualTo(101L);
        assertThat(discoverRanked.get(0).components().getNoClickPenalty()).isZero();
        assertThat(discoverRanked.get(2).candidate().id()).isEqualTo(100L);
        assertThat(discoverRanked.get(2).components().getRecentBonus()).isZero();

        RankCandidate f1 = candidate(201L, NOW - 500, NOW - 100, false, 0, 0, 0, 10, 0, 0);
        RankCandidate f2 = candidate(202L, NOW - 500, NOW - 100, false, 0, 0, 0, 99, 0, 0);
        RankCandidate f3 = candidate(203L, NOW - 500, NOW - 50, false, 0, 0, 0, 1, 0, 0);

        List<ScoredCandidate> featuredRanked = engine.rank(
                PoolConstants.SCENE_FEATURED,
                new RankingContext(NOW, hotWeights, Set.of(), Map.of()),
                List.of(f1, f2, f3)
        );
        assertThat(featuredRanked).extracting(sc -> sc.candidate().id()).containsExactly(203L, 202L, 201L);
    }

    private static RankCandidate candidate(
            long id,
            long publishTime,
            long updatedAt,
            boolean pinned,
            int pinType,
            long pinnedAt,
            long pinExpireAt,
            long realLikes,
            long validView,
            long finishRead
    ) {
        return new RankCandidate(
                id, id, "title-" + id, "", "", "", 1, 1, "", 0,
                "author", "space", "[]", List.of(1),
                pinned, pinType, pinnedAt, pinExpireAt,
                publishTime, updatedAt, 0, realLikes, validView, finishRead, 0
        );
    }
}
