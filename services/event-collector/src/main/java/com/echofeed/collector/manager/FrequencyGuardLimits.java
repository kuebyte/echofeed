package com.echofeed.collector.manager;

import java.util.Collections;
import java.util.List;

/**
 * 频控拦截模式下的分钟级限流阈值与豁免白名单。
 *
 * @param maxEventsPerMinute       单用户每分钟最大允许上报事件数
 * @param maxDeviceEventsPerMinute 单设备每分钟最大允许上报事件数
 * @param whitelistUids            豁免拦截的用户 ID 白名单
 */
public record FrequencyGuardLimits(
        long maxEventsPerMinute,
        long maxDeviceEventsPerMinute,
        List<String> whitelistUids
) {
    public FrequencyGuardLimits {
        whitelistUids = whitelistUids != null ? List.copyOf(whitelistUids) : Collections.emptyList();
    }
}
