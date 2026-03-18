package com.echofeed.collector.metrics;

import com.echofeed.collector.enums.FrequencyDimension;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * event-collector 业务观测指标封装（通过 Micrometer 暴露至 Prometheus {@code /actuator/prometheus}）。
 */
@Component
public class CollectorMetrics {

    private static final String METRIC_EVENTS_RECEIVED = "collector_events_received_total";
    private static final String METRIC_EVENTS_DELIVERED = "collector_events_delivered_total";
    private static final String METRIC_AUTH_REJECTED = "collector_auth_rejected_total";
    private static final String METRIC_FREQ_UPDATES = "collector_frequency_updates_total";
    private static final String METRIC_FREQ_BLOCKED = "collector_frequency_blocked_total";
    private static final String METRIC_FREQ_QUEUE_DROPPED = "collector_frequency_queue_dropped_total";

    private final MeterRegistry registry;

    public CollectorMetrics(@Nullable MeterRegistry registry) {
        this.registry = registry != null ? registry : new SimpleMeterRegistry();
    }

    /**
     * 记录受理的埋点事件数量（按接口与认证态分组）。
     */
    public void recordEventsReceived(String endpoint, boolean authenticated, int count) {
        if (count <= 0) {
            return;
        }
        registry.counter(
                METRIC_EVENTS_RECEIVED,
                "endpoint", safeTag(endpoint),
                "auth_state", authenticated ? "authenticated" : "anonymous"
        ).increment(count);
    }

    /**
     * 记录单条投递至目标 Kafka Topic 的成功或失败次数。
     */
    public void recordEventDelivered(String topic, boolean success) {
        recordEventsDelivered(topic, success ? 1 : 0, success ? 0 : 1);
    }

    /**
     * 批量记录投递至目标 Kafka Topic 的成功与失败事件数量。
     */
    public void recordEventsDelivered(String topic, int successCount, int failureCount) {
        String safeTopic = safeTag(topic);
        if (successCount > 0) {
            registry.counter(
                    METRIC_EVENTS_DELIVERED,
                    "topic", safeTopic,
                    "result", "success"
            ).increment(successCount);
        }
        if (failureCount > 0) {
            registry.counter(
                    METRIC_EVENTS_DELIVERED,
                    "topic", safeTopic,
                    "result", "failure"
            ).increment(failureCount);
        }
    }

    /**
     * 记录鉴权拒绝次数（如非法 Token、禁止匿名、内部令牌无效）。
     */
    public void recordAuthRejected(String reason) {
        registry.counter(
                METRIC_AUTH_REJECTED,
                "reason", safeTag(reason)
        ).increment();
    }

    /**
     * 记录频控计数增量写入（按维度与观测/拦截模式分组）。
     */
    public void recordFrequencyUpdate(FrequencyDimension dimension, boolean enforce, long delta) {
        if (delta <= 0L) {
            return;
        }
        registry.counter(
                METRIC_FREQ_UPDATES,
                "dimension", dimension != null ? dimension.getValue() : "unknown",
                "mode", enforce ? "enforce" : "observe"
        ).increment(delta);
    }

    /**
     * 记录频控限流拦截次数（按触发维度分组）。
     */
    public void recordFrequencyBlocked(FrequencyDimension dimension) {
        registry.counter(
                METRIC_FREQ_BLOCKED,
                "dimension", dimension != null ? dimension.getValue() : "unknown"
        ).increment();
    }

    /**
     * 记录异步频控队列满时丢弃的更新条数。
     */
    public void recordFrequencyQueueDropped(int count) {
        if (count <= 0) {
            return;
        }
        registry.counter(METRIC_FREQ_QUEUE_DROPPED).increment(count);
    }

    private static String safeTag(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : "unknown";
    }
}
