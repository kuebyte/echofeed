package com.echofeed.collector.manager;

/**
 * 复用同一 Redis 生命周期，同时提供分钟级频控写入、同步限流与 Top500 榜单查询能力。
 */
public interface FrequencyMonitoringStore extends FrequencyCounter, FrequencyRankingReader, AutoCloseable {

    @Override
    default void close() {
        // 默认无资源需回收
    }
}
