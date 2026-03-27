package com.echofeed.pool.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 内容池业务指标采集组件（基于 Micrometer / Prometheus，覆盖查询、排序降级、双消费处理与去重观测）。
 */
@Component
public class PoolMetrics {

    private final MeterRegistry registry;

    @Autowired
    public PoolMetrics(ObjectProvider<MeterRegistry> registryProvider) {
        this(registryProvider != null ? registryProvider.getIfAvailable(SimpleMeterRegistry::new) : new SimpleMeterRegistry());
    }

    public PoolMetrics(MeterRegistry registry) {
        this.registry = registry != null ? registry : new SimpleMeterRegistry();
    }

    public void recordInvertedQuery(long startNanos, String scene, String source, boolean success) {
        String status = success ? "ok" : "error";
        Timer.builder("community_pool_inverted_query_duration")
                .tag("scene", safeTag(scene))
                .tag("source", safeTag(source))
                .tag("status", status)
                .register(registry)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }

    public void recordForwardQuery(long startNanos, boolean success) {
        Timer.builder("community_pool_forward_query_duration")
                .tag("status", success ? "ok" : "error")
                .register(registry)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }

    public void recordExposureQuery(long startNanos, boolean success) {
        Timer.builder("community_pool_exposure_query_duration")
                .tag("status", success ? "ok" : "error")
                .register(registry)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }

    public void recordClickedQuery(long startNanos, boolean success) {
        Timer.builder("community_pool_clicked_query_duration")
                .tag("status", success ? "ok" : "error")
                .register(registry)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }

    public void recordBrowseDuration(long startNanos, String outcome) {
        Timer.builder("community_pool_browse_duration_query")
                .tag("outcome", safeTag(outcome))
                .register(registry)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }

    public void recordFeedRank(long startNanos, String scene, boolean degraded) {
        Timer.builder("community_pool_feed_rank_duration")
                .tag("scene", safeTag(scene))
                .tag("degraded", String.valueOf(degraded))
                .register(registry)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }

    public void recordPostEvent(String audience, String eventType, boolean success) {
        Counter.builder("community_pool_post_events_total")
                .tag("audience", safeTag(audience))
                .tag("event_type", safeTag(eventType))
                .tag("status", success ? "ok" : "error")
                .register(registry)
                .increment();
    }

    public void recordPostEventDrop(String reason, String eventType) {
        Counter.builder("community_pool_post_events_dropped_total")
                .tag("reason", safeTag(reason))
                .tag("event_type", safeTag(eventType))
                .register(registry)
                .increment();
    }

    public void recordReportEvent(String eventType, String scene) {
        Counter.builder("community_pool_report_events_total")
                .tag("event", safeTag(eventType))
                .tag("scene", safeTag(scene))
                .register(registry)
                .increment();
    }

    public void recordReportDrop(String reason, String scene) {
        Counter.builder("community_pool_report_events_dropped_total")
                .tag("reason", safeTag(reason))
                .tag("scene", safeTag(scene))
                .register(registry)
                .increment();
    }

    public void recordDedup(String eventType, boolean firstSeen) {
        Counter.builder("community_pool_report_dedup_total")
                .tag("event", safeTag(eventType))
                .tag("result", firstSeen ? "miss" : "hit")
                .register(registry)
                .increment();
    }

    private static String safeTag(String value) {
        return (value == null || value.isBlank()) ? "unknown" : value.trim();
    }
}
