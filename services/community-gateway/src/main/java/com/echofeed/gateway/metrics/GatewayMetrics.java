package com.echofeed.gateway.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 网关业务指标打点器（基于 Micrometer Prometheus，兼容单测无 MeterRegistry 环境）。
 */
@Component
public class GatewayMetrics {

    private final MeterRegistry registry;

    public GatewayMetrics(ObjectProvider<MeterRegistry> registryProvider) {
        this.registry = registryProvider != null ? registryProvider.getIfAvailable() : null;
    }

    public static GatewayMetrics noop() {
        return new GatewayMetrics(null);
    }

    public void recordFeedGet(String scene, long durationMs, boolean success) {
        if (registry == null) {
            return;
        }
        String s = scene != null ? scene : "discover";
        String result = success ? "ok" : "error";
        Timer.builder("gateway_feed_get_duration")
                .tag("scene", s)
                .tag("result", result)
                .register(registry)
                .record(Math.max(durationMs, 0L), TimeUnit.MILLISECONDS);
    }

    public void recordFeedStep(String scene, String step, long durationMs) {
        if (registry == null) {
            return;
        }
        Timer.builder("gateway_feed_step_duration")
                .tag("scene", scene != null ? scene : "discover")
                .tag("step", step)
                .register(registry)
                .record(Math.max(durationMs, 0L), TimeUnit.MILLISECONDS);
    }

    public void recordFeedRecallSize(String scene, int size) {
        if (registry == null) {
            return;
        }
        DistributionSummary.builder("gateway_feed_recall_size")
                .tag("scene", scene != null ? scene : "discover")
                .register(registry)
                .record(Math.max(size, 0));
    }

    public void recordFeedWriteExposureFail(String scene) {
        if (registry == null) {
            return;
        }
        Counter.builder("gateway_feed_write_exposure_fail_total")
                .tag("scene", scene != null ? scene : "discover")
                .register(registry)
                .increment();
    }

    public void recordChannelAdmission(String result) {
        if (registry == null) {
            return;
        }
        Counter.builder("gateway_channel_admission_total")
                .tag("result", result)
                .register(registry)
                .increment();
    }

    public void recordChannelCommentGate(String result) {
        if (registry == null) {
            return;
        }
        Counter.builder("gateway_channel_comment_gate_total")
                .tag("result", result)
                .register(registry)
                .increment();
    }

    public void recordLikeRateLimit() {
        if (registry == null) {
            return;
        }
        Counter.builder("gateway_like_rate_limit_total")
                .register(registry)
                .increment();
    }

    public void recordCommentProxy(Duration duration, String reason) {
        if (registry == null) {
            return;
        }
        Timer.builder("gateway_comment_proxy_duration")
                .tag("reason", reason != null && !reason.isBlank() ? reason : "unknown")
                .register(registry)
                .record(duration);
    }

    public void recordUploadPresign(long durationMs, boolean success) {
        if (registry == null) {
            return;
        }
        Timer.builder("gateway_upload_presign_duration")
                .tag("result", success ? "ok" : "error")
                .register(registry)
                .record(Math.max(durationMs, 0L), TimeUnit.MILLISECONDS);
    }
}
