package com.echofeed.gateway.manager;

import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.converter.FeedCardConverter;
import com.echofeed.gateway.model.ActiveScenePin;
import com.echofeed.gateway.model.PostProjection;
import com.echofeed.gateway.model.RecalledPost;
import com.echofeed.gateway.model.ScoreComponents;
import com.echofeed.gateway.model.ScoredPost;
import com.echofeed.gateway.model.ScoringWeights;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Feed 召回 RRF 融合、会话去重、多场景置顶合并、精排打分与稳定决胜排序管理器（全量使用标准 {@link Set} 语义）。
 */
@Component
@RequiredArgsConstructor
public class FeedRankingManager {

    private static final int DEFAULT_RRF_K = 60;
    private static final int LIKE_RATE_FLOOR_VIEW = 20;
    private static final double LIKE_RATE_WEIGHT = 0.3;
    private static final double FINISH_RATE_WEIGHT = 0.7;

    /**
     * discover 场景决胜规则：final DESC -> sortTime DESC -> uv DESC -> id DESC
     */
    private static final Comparator<ScoredPost> DISCOVER_COMPARATOR = (a, b) -> {
        int cmp = Double.compare(b.components().finalScore(), a.components().finalScore());
        if (cmp != 0) {
            return cmp;
        }
        cmp = Long.compare(b.post().sortTime(), a.post().sortTime());
        if (cmp != 0) {
            return cmp;
        }
        cmp = Integer.compare(b.post().getUv(), a.post().getUv());
        if (cmp != 0) {
            return cmp;
        }
        return Long.compare(b.post().getId(), a.post().getId());
    };

    /**
     * featured 场景决胜规则：sortTime DESC -> realLikeCount DESC -> id DESC
     */
    private static final Comparator<ScoredPost> FEATURED_COMPARATOR = (a, b) -> {
        int cmp = Long.compare(b.post().sortTime(), a.post().sortTime());
        if (cmp != 0) {
            return cmp;
        }
        cmp = Integer.compare(b.post().getRealLikeCount(), a.post().getRealLikeCount());
        if (cmp != 0) {
            return cmp;
        }
        return Long.compare(b.post().getId(), a.post().getId());
    };

    private final FeedCardConverter feedCardConverter;

    /**
     * 置顶合并结果：包含更新优质置顶标记后的普通候选集与可选首条有效强置顶。
     */
    public record PinMergeResult(List<PostProjection> regularPosts, ActiveScenePin strongPin) {
    }

    /**
     * RRF（Reciprocal Rank Fusion）多路召回融合：得分降序，平分按 postId 升序稳定决胜。
     */
    public List<Long> rrfMerge(List<List<RecalledPost>> channels, int k) {
        int smoothK = k > 0 ? k : DEFAULT_RRF_K;
        Map<Long, Double> scores = new HashMap<>();
        if (channels != null) {
            for (List<RecalledPost> source : channels) {
                if (source == null) {
                    continue;
                }
                for (RecalledPost p : source) {
                    scores.merge(p.postId(), 1.0 / (smoothK + p.rank()), Double::sum);
                }
            }
        }
        if (scores.isEmpty()) {
            return List.of();
        }
        return scores.entrySet().stream()
                .sorted((a, b) -> {
                    int cmp = Double.compare(b.getValue(), a.getValue());
                    if (cmp != 0) {
                        return cmp;
                    }
                    return Long.compare(a.getKey(), b.getKey());
                })
                .map(Map.Entry::getKey)
                .toList();
    }

    /**
     * 基于会话已曝光集合过滤候选帖子 ID，保留原始召回顺序。
     */
    public List<Long> filterExposed(List<Long> recalledIds, Set<Long> exposedIds) {
        if (recalledIds == null || recalledIds.isEmpty()) {
            return List.of();
        }
        if (exposedIds == null || exposedIds.isEmpty()) {
            return new ArrayList<>(recalledIds);
        }
        List<Long> filtered = new ArrayList<>(recalledIds.size());
        for (Long id : recalledIds) {
            if (!exposedIds.contains(id)) {
                filtered.add(id);
            }
        }
        return filtered;
    }

    /**
     * 基于用户累计曝光计数与已点击集合计算“多次曝光未点击”帖子集合。
     */
    public Set<Long> computeNoClickSet(Map<Long, Integer> exposures, Set<Long> clickedIds, int threshold) {
        if (exposures == null || exposures.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> safeClicked = clickedIds != null ? clickedIds : Collections.emptySet();
        Set<Long> out = new HashSet<>();
        for (Map.Entry<Long, Integer> entry : exposures.entrySet()) {
            if (entry.getKey() != null
                    && entry.getValue() != null
                    && entry.getValue() >= threshold
                    && !safeClicked.contains(entry.getKey())) {
                out.add(entry.getKey());
            }
        }
        return out;
    }

    /**
     * discover 场景多场景置顶 v2 合并：剔除过期置顶，提取首条强置顶，并将活跃优质置顶回填至普通候选集。
     */
    public PinMergeResult mergeDiscoverPins(List<PostProjection> posts, List<ActiveScenePin> pins, Instant now) {
        Map<Long, ActiveScenePin> qualityMap = new HashMap<>();
        Set<Long> strongIds = new HashSet<>();
        ActiveScenePin firstStrong = null;
        long nowSec = now.getEpochSecond();

        if (pins != null) {
            for (ActiveScenePin pin : pins) {
                if (pin == null || pin.getExpireAt() <= nowSec) {
                    continue;
                }
                if (CommunityConstants.SCENE_PIN_TYPE_STRONG.equals(pin.getPinType())) {
                    strongIds.add(pin.getPostRecordId());
                    if (firstStrong == null) {
                        firstStrong = pin;
                    }
                } else if (CommunityConstants.SCENE_PIN_TYPE_QUALITY.equals(pin.getPinType())) {
                    qualityMap.put(pin.getPostRecordId(), pin);
                }
            }
        }

        List<PostProjection> regular = new ArrayList<>(posts != null ? posts.size() : 0);
        if (posts != null) {
            for (PostProjection raw : posts) {
                if (strongIds.contains(raw.getId())) {
                    continue;
                }
                // 多场景置顶 v2 为权威真相源：先清空旧置顶字段再按活跃列表回填
                PostProjection copy = feedCardConverter.copyProjection(raw);
                copy.setPinned(false);
                copy.setPinType("");
                copy.setPinExpireAt(0L);
                copy.setScenePinResolved(true);
                ActiveScenePin qualityPin = qualityMap.get(copy.getId());
                if (qualityPin != null) {
                    copy.setPinned(true);
                    copy.setPinType(CommunityConstants.SCENE_PIN_TYPE_QUALITY);
                    copy.setPinExpireAt(qualityPin.getExpireAt());
                }
                regular.add(copy);
            }
        }
        return new PinMergeResult(regular, firstStrong);
    }

    /**
     * 对指定场景候选帖子执行精排打分与稳定决胜排序。
     */
    public List<ScoredPost> rank(
            String scene,
            Instant now,
            List<PostProjection> candidates,
            Set<Long> readIds,
            Set<Long> noClickIds,
            ScoringWeights weights
    ) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        ScoringWeights w = weights != null ? weights : ScoringWeights.defaults();
        List<ScoredPost> scored = new ArrayList<>(candidates.size());
        if (CommunityConstants.SCENE_FEATURED.equals(scene)) {
            for (PostProjection post : candidates) {
                ScoreComponents comp = new ScoreComponents(0, 0, 0, 0, 0, 0.0, (double) post.sortTime());
                scored.add(new ScoredPost(post, comp));
            }
            scored.sort(FEATURED_COMPARATOR);
            return scored;
        }

        for (PostProjection post : candidates) {
            ScoreComponents comp = scoreDiscover(post, now, readIds, noClickIds, w);
            scored.add(new ScoredPost(post, comp));
        }
        scored.sort(DISCOVER_COMPARATOR);
        return scored;
    }

    /**
     * 计算 discover 主发现流单帖综合得分明细（基础分 + 置顶加成 + 新帖时效 + 曝光未点降权 + 已读沉底 + 优质回捞）。
     */
    public ScoreComponents scoreDiscover(
            PostProjection post,
            Instant now,
            Set<Long> readIds,
            Set<Long> noClickIds,
            ScoringWeights w
    ) {
        int base = w.base();
        int pinBonus = post.isPinnedAt(now) ? w.pinBonus() : 0;

        long ageSec = Math.max(now.getEpochSecond() - post.getPublishTime(), 0L);
        double ageHours = ageSec / 3600.0;

        boolean isRead = readIds != null && readIds.contains(post.getId());
        int readPenalty = isRead ? w.readPenalty() : 0;

        int recentBonus = ageHours <= (double) w.recentBoostCapHr() ? w.recentBonus() : 0;

        boolean isNoClick = !isRead && noClickIds != null && noClickIds.contains(post.getId());
        int noClickPenalty = isNoClick ? w.noClickPenalty() : 0;

        double qualityRecall = 0.0;
        if (!isRead && ageHours > (double) w.recentBoostCapHr() && post.getValidView() >= w.minValidView()) {
            qualityRecall = computeQualityRecall(post, ageHours, w);
        }

        double finalScore = (double) (base + pinBonus + recentBonus + noClickPenalty + readPenalty) + qualityRecall;
        return new ScoreComponents(base, pinBonus, recentBonus, noClickPenalty, readPenalty, qualityRecall, finalScore);
    }

    /**
     * 计算优质老帖回捞得分：like_rate * 0.3 + finish_rate * 0.7 乘以时间段上限系数。
     */
    double computeQualityRecall(PostProjection post, double ageHours, ScoringWeights w) {
        if (post.getValidView() < w.minValidView() || post.getValidView() == 0) {
            return 0.0;
        }
        int likeDenom = Math.max(post.getValidView(), LIKE_RATE_FLOOR_VIEW);
        double likeRate = (double) post.getRealLikeCount() / (double) likeDenom;
        double finishRate = (double) post.getFinishReadCount() / (double) post.getValidView();
        double raw = likeRate * LIKE_RATE_WEIGHT + finishRate * FINISH_RATE_WEIGHT;

        if (ageHours <= (double) w.recentBoostCapHr()) {
            return 0.0;
        }
        if (ageHours <= (double) w.longTermBoundaryHr()) {
            return raw * w.recentBoostLimit();
        }
        return raw * w.longTermBoostLimit();
    }
}
