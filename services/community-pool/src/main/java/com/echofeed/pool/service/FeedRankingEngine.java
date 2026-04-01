package com.echofeed.pool.service;

import com.echofeed.api.pool.dto.ScoreComponentsDTO;
import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.config.PoolDynamicConfig.RankingDynamicConfig;
import com.echofeed.pool.constant.PoolConstants;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 多场景 Feed 精排打分与决胜排序引擎，动态权重由 Nacos {@code dcc-community-pool.yaml} 实时热更新驱动。
 * <p>
 * <ul>
 *     <li><b>discover 主发现流</b>：基础分 + 置顶加权（强置顶居首、优质置顶 +200）+ 新帖 24h 时效加成（+100）
 *     + 曝光未点降权（曝光 >= 3 次且未读：-80）+ 已读沉底（-500）+ 优质老帖回捞；</li>
 *     <li><b>featured 精选频道</b>：强置顶优先，其余按更新时间/发布时间倒序 + 点赞数倒序 + ID 倒序稳定排序。</li>
 * </ul>
 */
@Component
@ConditionalOnPoolRole(PoolRole.API)
public class FeedRankingEngine {

    private static final long LIKE_RATE_FLOOR_VIEW = 20L;
    private static final double LIKE_RATE_WEIGHT = 0.3;
    private static final double FINISH_RATE_WEIGHT = 0.7;

    /**
     * 对候选帖子集合执行多因子打分与决胜排序（返回新列表，不修改入参）。
     */
    public List<ScoredCandidate> rank(String scene, RankingContext ctx, List<RankCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        String normalizedScene = (scene == null || scene.isBlank()) ? PoolConstants.SCENE_DISCOVER : scene.trim();
        RankingDynamicConfig weights = ctx.weights() != null ? ctx.weights() : new RankingDynamicConfig();

        List<ScoredCandidate> scored = new ArrayList<>(candidates.size());
        for (RankCandidate candidate : candidates) {
            ScoreComponentsDTO comp = PoolConstants.SCENE_FEATURED.equals(normalizedScene)
                    ? scoreFeatured(candidate)
                    : scoreDiscover(ctx, weights, candidate);
            scored.add(new ScoredCandidate(candidate, comp));
        }

        if (PoolConstants.SCENE_FEATURED.equals(normalizedScene)) {
            scored.sort(featuredComparator());
        } else {
            scored.sort(discoverComparator());
        }
        return scored;
    }

    /**
     * 计算单帖在 discover 主发现流中的多因子评分拆解。
     */
    public ScoreComponentsDTO scoreDiscover(RankingContext ctx, RankingDynamicConfig w, RankCandidate post) {
        ScoreComponentsDTO comp = new ScoreComponentsDTO();
        comp.setPostId(post.id());
        comp.setBase(w.getBase());

        boolean effectivePinned = post.isEffectivelyPinned(ctx.nowUnix());
        if (effectivePinned) {
            comp.setPinBonus(w.getPinBonus());
        }

        long ageSec = Math.max(ctx.nowUnix() - post.publishTime(), 0L);
        double ageHours = ageSec / 3600.0;

        boolean isRead = ctx.readPostIds() != null && ctx.readPostIds().contains(post.id());
        if (isRead) {
            comp.setReadPenalty(w.getReadPenalty());
        }

        int recentWindowHr = w.getRecentBoostCapHr() > 0 ? w.getRecentBoostCapHr() : 24;
        if (ageHours <= recentWindowHr) {
            comp.setRecentBonus(w.getRecentBonus());
        }

        // 曝光未点击降权：仅对未读帖生效，曝光次数达到动态阈值（默认 3 次）触发降权（默认 -80）
        if (!isRead && isNoClickTriggered(ctx, w, post.id())) {
            comp.setNoClickPenalty(w.getNoClickPenalty());
        }

        // 优质老帖回捞：仅对未读、超过新帖窗口且有效浏览达标的帖子生效
        if (!isRead && ageHours > recentWindowHr && post.validViewCount() >= w.getMinValidView()) {
            comp.setQualityRecall(computeQualityRecall(post, ageHours, w));
        }

        double finalScore = comp.getBase()
                + comp.getPinBonus()
                + comp.getRecentBonus()
                + comp.getNoClickPenalty()
                + comp.getReadPenalty()
                + comp.getQualityRecall();
        comp.setFinalScore(finalScore);
        return comp;
    }

    /**
     * 精选频道轻量排序评分（以有效排序时间为分值）。
     */
    public ScoreComponentsDTO scoreFeatured(RankCandidate post) {
        ScoreComponentsDTO comp = new ScoreComponentsDTO();
        comp.setPostId(post.id());
        comp.setFinalScore((double) post.sortTime());
        return comp;
    }

    private boolean isNoClickTriggered(RankingContext ctx, RankingDynamicConfig w, long postId) {
        if (ctx.exposureCounts() == null || ctx.exposureCounts().isEmpty()) {
            return false;
        }
        int threshold = Math.max(1, w.getNoClickExposureThreshold());
        long count = ctx.exposureCounts().getOrDefault(postId, 0L);
        return count >= threshold;
    }

    /**
     * 优质老帖回捞得分：
     * {@code like_rate = real_like_count / max(valid_view, 20)}，
     * {@code finish_rate = finish_read_count / valid_view}，
     * {@code raw = like_rate * 0.3 + finish_rate * 0.7}。
     */
    static double computeQualityRecall(RankCandidate post, double ageHours, RankingDynamicConfig w) {
        long validView = post.validViewCount();
        if (validView < w.getMinValidView() || validView <= 0L) {
            return 0.0;
        }
        long likeDenom = Math.max(validView, LIKE_RATE_FLOOR_VIEW);
        double likeRate = (double) post.realLikeCount() / (double) likeDenom;
        double finishRate = (double) post.finishReadCount() / (double) validView;
        double raw = likeRate * LIKE_RATE_WEIGHT + finishRate * FINISH_RATE_WEIGHT;

        int recentWindowHr = w.getRecentBoostCapHr() > 0 ? w.getRecentBoostCapHr() : 24;
        if (ageHours <= recentWindowHr) {
            return 0.0;
        }
        if (ageHours <= w.getLongTermBoundaryHr()) {
            return raw * w.getRecentBoostLimit();
        }
        return raw * w.getLongTermBoostLimit();
    }

    private static Comparator<ScoredCandidate> discoverComparator() {
        return (a, b) -> {
            // 1. 强置顶（pin_type=1）始终置于最前，强置顶之间按置顶时间倒序
            boolean aStrong = a.candidate().pinType() == PoolConstants.PIN_TYPE_STRONG;
            boolean bStrong = b.candidate().pinType() == PoolConstants.PIN_TYPE_STRONG;
            if (aStrong != bStrong) {
                return aStrong ? -1 : 1;
            }
            if (aStrong) {
                int cmpPinTime = Long.compare(b.candidate().pinnedAt(), a.candidate().pinnedAt());
                if (cmpPinTime != 0) {
                    return cmpPinTime;
                }
            }
            // 2. 综合得分降序
            int cmpScore = Double.compare(b.components().getFinalScore(), a.components().getFinalScore());
            if (cmpScore != 0) {
                return cmpScore;
            }
            // 3. 排序时间降序
            int cmpTime = Long.compare(b.candidate().sortTime(), a.candidate().sortTime());
            if (cmpTime != 0) {
                return cmpTime;
            }
            // 4. 有效浏览数降序
            int cmpUv = Long.compare(b.candidate().validViewCount(), a.candidate().validViewCount());
            if (cmpUv != 0) {
                return cmpUv;
            }
            // 5. 帖子 ID 降序稳定决胜
            return Long.compare(b.candidate().id(), a.candidate().id());
        };
    }

    private static Comparator<ScoredCandidate> featuredComparator() {
        return (a, b) -> {
            boolean aStrong = a.candidate().pinType() == PoolConstants.PIN_TYPE_STRONG;
            boolean bStrong = b.candidate().pinType() == PoolConstants.PIN_TYPE_STRONG;
            if (aStrong != bStrong) {
                return aStrong ? -1 : 1;
            }
            int cmpTime = Long.compare(b.candidate().sortTime(), a.candidate().sortTime());
            if (cmpTime != 0) {
                return cmpTime;
            }
            int cmpLikes = Long.compare(b.candidate().realLikeCount(), a.candidate().realLikeCount());
            if (cmpLikes != 0) {
                return cmpLikes;
            }
            return Long.compare(b.candidate().id(), a.candidate().id());
        };
    }

    /** 排序上下文快照 */
    public record RankingContext(
            long nowUnix,
            RankingDynamicConfig weights,
            Set<Long> readPostIds,
            Map<Long, Long> exposureCounts
    ) {
    }

    /** 参与排序的单帖候选投影 */
    public record RankCandidate(
            long id,
            long postId,
            String title,
            String summary,
            String cover,
            String coverUrl,
            int coverType,
            long postType,
            String videoUrl,
            int videoDuration,
            String authorName,
            String spaceName,
            String tags,
            List<Integer> targetAudience,
            boolean pinned,
            int pinType,
            long pinnedAt,
            long pinExpireAt,
            long publishTime,
            long updatedAt,
            long baseLikeCount,
            long realLikeCount,
            long validViewCount,
            long finishReadCount,
            long exposureCount
    ) {
        public boolean isEffectivelyPinned(long nowUnix) {
            if (!pinned) {
                return false;
            }
            return pinExpireAt <= 0L || pinExpireAt > nowUnix;
        }

        public long sortTime() {
            return updatedAt > 0L ? updatedAt : publishTime;
        }
    }

    /** 携带得分明细的排序结果项 */
    public record ScoredCandidate(RankCandidate candidate, ScoreComponentsDTO components) {
    }
}
