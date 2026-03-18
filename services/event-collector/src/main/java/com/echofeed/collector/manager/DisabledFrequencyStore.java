package com.echofeed.collector.manager;

import com.echofeed.collector.constant.FrequencyTimeWindow;
import com.echofeed.collector.enums.FrequencyDimension;
import com.echofeed.collector.exception.FrequencyRankingUnavailableException;
import com.echofeed.collector.vo.FrequencyRankEntryVO;

import java.util.List;

/**
 * 当频控 Redis 未启用或队列容量配置为 0 时的降级实现：
 * 写入静默忽略、同步限流按 fail-open 放行、榜单查询抛出不可用异常。
 */
public class DisabledFrequencyStore implements FrequencyMonitoringStore {

    private final String uidKeyPrefix;
    private final String deviceKeyPrefix;

    public DisabledFrequencyStore(String uidKeyPrefix, String deviceKeyPrefix) {
        this.uidKeyPrefix = (uidKeyPrefix != null && !uidKeyPrefix.isBlank())
                ? uidKeyPrefix.trim()
                : FrequencyTimeWindow.DEFAULT_UID_KEY_PREFIX;
        this.deviceKeyPrefix = (deviceKeyPrefix != null && !deviceKeyPrefix.isBlank())
                ? deviceKeyPrefix.trim()
                : FrequencyTimeWindow.DEFAULT_DEVICE_KEY_PREFIX;
    }

    @Override
    public void submit(List<FrequencyUpdate> updates) {
        // 频控未启用时静默忽略
    }

    @Override
    public FrequencyGuardDecision checkAndIncrement(List<FrequencyUpdate> updates, FrequencyGuardLimits limits) {
        return FrequencyGuardDecision.allow();
    }

    @Override
    public String keyFor(String minute, FrequencyDimension dimension) {
        if (dimension == FrequencyDimension.UID) {
            return FrequencyTimeWindow.minuteKeyWithPrefix(uidKeyPrefix, minute, dimension);
        }
        return FrequencyTimeWindow.minuteKeyWithPrefix(deviceKeyPrefix, minute, dimension);
    }

    @Override
    public List<FrequencyRankEntryVO> top500(String minute, FrequencyDimension dimension) {
        throw new FrequencyRankingUnavailableException("分钟级频控存储未启用");
    }
}
