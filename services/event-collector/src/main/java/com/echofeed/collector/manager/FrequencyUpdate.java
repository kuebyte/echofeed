package com.echofeed.collector.manager;

import com.echofeed.collector.enums.FrequencyDimension;

/**
 * 单次上报请求对指定分钟 ZSET 某个身份维度的计数增量。
 *
 * @param dimension 统计维度（uid 或 device_id）
 * @param minute    北京时间自然分钟（yyyyMMddHHmm）
 * @param key       完整 Redis ZSET Key（如 {@code collector:freq:uid:202612181530}）
 * @param member    已校验的真实用户 ID 或设备 ID
 * @param delta     增量事件数（<=0 时按 1 处理）
 */
public record FrequencyUpdate(
        FrequencyDimension dimension,
        String minute,
        String key,
        String member,
        long delta
) {
    /**
     * 返回规范化后的正整数增量。
     */
    public long effectiveDelta() {
        return delta > 0L ? delta : 1L;
    }
}
