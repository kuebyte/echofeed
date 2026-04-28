package com.echofeed.gateway.model;

/**
 * Feed 精排打分权重快照（对齐 Nacos dcc-community-gateway.yaml 权重配置）。
 */
public record ScoringWeights(
        int base,
        int pinBonus,
        int recentBonus,
        int noClickPenalty,
        int readPenalty,
        int recentBoostCapHr,
        int minValidView,
        double recentBoostLimit,
        double longTermBoostLimit,
        int longTermBoundaryHr,
        int pinEffectiveHr
) {
    /**
     * 编译期默认精排权重。
     */
    public static ScoringWeights defaults() {
        return new ScoringWeights(50, 200, 100, -80, -500, 24, 10, 70.0, 20.0, 168, 24);
    }
}
