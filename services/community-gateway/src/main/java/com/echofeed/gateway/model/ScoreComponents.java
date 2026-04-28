package com.echofeed.gateway.model;

/**
 * 单帖精排得分拆解明细，用于调试模式（debug=true）输出与线上打分观测。
 */
public record ScoreComponents(
        int base,
        int pinBonus,
        int recentBonus,
        int noClickPenalty,
        int readPenalty,
        double qualityRecall,
        double finalScore
) {
    public static ScoreComponents zero() {
        return new ScoreComponents(0, 0, 0, 0, 0, 0.0, 0.0);
    }
}
