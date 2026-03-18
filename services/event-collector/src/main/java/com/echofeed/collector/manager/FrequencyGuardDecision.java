package com.echofeed.collector.manager;

import com.echofeed.collector.enums.FrequencyDimension;

/**
 * 同步频控检查判定结果。
 *
 * @param allowed           是否放行本次上报请求
 * @param exceededDimension 触发超限的统计维度（放行时为 null）
 * @param member            触发超限的 UID 或设备 ID（放行时为空）
 * @param currentCount      累加后的当前分钟计数
 * @param limit             生效的分钟级阈值上限
 */
public record FrequencyGuardDecision(
        boolean allowed,
        FrequencyDimension exceededDimension,
        String member,
        long currentCount,
        long limit
) {
    private static final FrequencyGuardDecision ALLOWED = new FrequencyGuardDecision(true, null, "", 0L, 0L);

    /**
     * 返回放行结果。
     */
    public static FrequencyGuardDecision allow() {
        return ALLOWED;
    }

    /**
     * 构造超限拦截结果。
     */
    public static FrequencyGuardDecision block(
            FrequencyDimension dimension,
            String member,
            long currentCount,
            long limit
    ) {
        return new FrequencyGuardDecision(false, dimension, member != null ? member : "", currentCount, limit);
    }
}
