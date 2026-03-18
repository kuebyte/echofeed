package com.echofeed.collector.manager;

import com.echofeed.collector.enums.FrequencyDimension;

import java.util.List;

/**
 * 分钟级频控计数器抽象，提供观测模式异步入队与拦截模式同步 Pipeline 原子校验累加能力。
 */
public interface FrequencyCounter {

    /**
     * 将合并后的分钟级计数增量异步入队；队列满或停机阶段丢弃，绝不阻塞 HTTP 上报热路径。
     */
    void submit(List<FrequencyUpdate> updates);

    /**
     * 拦截模式下通过 Redis Pipeline 同步执行原子累加并判断是否超出分钟级限流阈值；
     * 命中白名单 UID 仅计数不拦截；Redis 异常时按 fail-open 原则放行。
     */
    FrequencyGuardDecision checkAndIncrement(List<FrequencyUpdate> updates, FrequencyGuardLimits limits);

    /**
     * 按当前配置前缀生成指定分钟与维度的完整 Redis ZSET Key。
     */
    String keyFor(String minute, FrequencyDimension dimension);
}
