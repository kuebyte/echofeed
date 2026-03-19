package com.echofeed.collector.service;

import com.echofeed.collector.config.DynamicCollectorConfig;
import com.echofeed.collector.config.DynamicCollectorConfigService;
import com.echofeed.collector.config.EventCollectorProperties;
import com.echofeed.collector.dto.BatchEventReportDTO;
import com.echofeed.collector.dto.SingleEventReportDTO;
import com.echofeed.collector.enums.CollectorErrorCode;
import com.echofeed.collector.manager.EventIdentitySanitizer;
import com.echofeed.collector.manager.FrequencyCounter;
import com.echofeed.collector.manager.FrequencyEventExtractor;
import com.echofeed.collector.manager.FrequencyGuardDecision;
import com.echofeed.collector.manager.FrequencyGuardLimits;
import com.echofeed.collector.manager.FrequencyUpdate;
import com.echofeed.collector.metrics.CollectorMetrics;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 埋点上报主链路编排服务：
 * <ul>
 *     <li>接收单次流反序列化后的 DTO，彻底消除同一请求体的重复解析；</li>
 *     <li>统一编排频控拦截检查（{@code enforce=true}）、身份防伪造清洗、Kafka 批量异步投递、Micrometer 指标打点及观测模式异步频控入队（{@code enforce=false}）。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventIngestionService {

    private static final String ENDPOINT_REPORT = "report";
    private static final String ENDPOINT_BATCH = "batch";
    private static final String ENDPOINT_DURATION_BATCH = "duration_batch";

    private final EventCollectorService collectorService;
    private final EventIdentitySanitizer identitySanitizer;
    private final FrequencyEventExtractor frequencyExtractor;
    private final FrequencyCounter frequencyCounter;
    private final EventCollectorProperties properties;
    private final DynamicCollectorConfigService dynamicConfigService;
    private final CollectorMetrics metrics;
    private final Clock clock;

    /**
     * 受理单条埋点事件上报（{@code POST /api/v1/events/report}）。
     */
    public void ingestSingle(SingleEventReportDTO request, UserContext userContext) {
        Instant receivedAt = clock.instant();
        UserContext effectiveUser = userContext != null ? userContext : UserContext.anonymous();
        JsonNode event = request.getPayload();
        DynamicCollectorConfig.EffectiveFrequencyGuard guard = effectiveFrequencyGuard();

        List<FrequencyUpdate> updates = extractSingleUpdates(receivedAt, event, effectiveUser);
        boolean checked = enforceFrequencyGuardIfNeeded(guard, updates);

        JsonNode sanitized = identitySanitizer.sanitize(event, effectiveUser);
        collectorService.reportSingle(sanitized);
        metrics.recordEventsReceived(ENDPOINT_REPORT, EventIdentitySanitizer.isAuthenticatedUser(effectiveUser), 1);

        submitFrequencyIfObserveMode(checked, updates);
    }

    /**
     * 受理批量埋点事件上报（{@code POST /api/v1/events/batch}）。
     */
    public void ingestBatch(BatchEventReportDTO request, UserContext userContext) {
        ingestBatchInternal(request, userContext, false, ENDPOINT_BATCH);
    }

    /**
     * 受理批量页面停留时长埋点上报（{@code POST /api/v1/events/duration/batch}）。
     */
    public void ingestDurationBatch(BatchEventReportDTO request, UserContext userContext) {
        ingestBatchInternal(request, userContext, true, ENDPOINT_DURATION_BATCH);
    }

    private void ingestBatchInternal(
            BatchEventReportDTO request,
            UserContext userContext,
            boolean durationOnly,
            String endpointTag
    ) {
        Instant receivedAt = clock.instant();
        UserContext effectiveUser = userContext != null ? userContext : UserContext.anonymous();
        List<JsonNode> items = request.getEvents();
        DynamicCollectorConfig.EffectiveFrequencyGuard guard = effectiveFrequencyGuard();

        List<FrequencyUpdate> updates = extractBatchUpdates(receivedAt, items, effectiveUser);
        boolean checked = enforceFrequencyGuardIfNeeded(guard, updates);

        List<JsonNode> sanitizedList = new ArrayList<>(items.size());
        for (JsonNode item : items) {
            sanitizedList.add(identitySanitizer.sanitize(item, effectiveUser));
        }
        if (durationOnly) {
            collectorService.reportDurationBatch(sanitizedList);
        } else {
            collectorService.reportBatch(sanitizedList);
        }
        metrics.recordEventsReceived(endpointTag, EventIdentitySanitizer.isAuthenticatedUser(effectiveUser), sanitizedList.size());

        submitFrequencyIfObserveMode(checked, updates);
    }

    private List<FrequencyUpdate> extractSingleUpdates(Instant receivedAt, JsonNode event, UserContext userContext) {
        if (frequencyCounter == null) {
            return List.of();
        }
        return frequencyExtractor.extractSingle(receivedAt, event, userContext, frequencyCounter::keyFor);
    }

    private List<FrequencyUpdate> extractBatchUpdates(Instant receivedAt, List<JsonNode> items, UserContext userContext) {
        if (frequencyCounter == null || items == null || items.isEmpty()) {
            return List.of();
        }
        return frequencyExtractor.extractBatch(receivedAt, items, userContext, frequencyCounter::keyFor);
    }

    /**
     * 拦截模式（{@code enforce=true}）下进入 Kafka 投递前执行同步 Pipeline 频控校验；超限时抛出 429 业务异常阻断投递。
     */
    private boolean enforceFrequencyGuardIfNeeded(
            DynamicCollectorConfig.EffectiveFrequencyGuard guard,
            List<FrequencyUpdate> updates
    ) {
        if (!guard.enforce() || frequencyCounter == null || updates.isEmpty()) {
            return false;
        }
        FrequencyGuardLimits limits = new FrequencyGuardLimits(
                guard.maxEventsPerMinute(),
                guard.maxDeviceEventsPerMinute(),
                guard.whitelistUids()
        );
        FrequencyGuardDecision decision = frequencyCounter.checkAndIncrement(updates, limits);
        if (!decision.allowed()) {
            metrics.recordFrequencyBlocked(decision.exceededDimension());
            log.warn("频控拦截触发限流: dimension={}, member={}, count={}, limit={}",
                    decision.exceededDimension(), decision.member(), decision.currentCount(), decision.limit());
            throw new BusinessException(CollectorErrorCode.ERR_RATE_LIMITED);
        }
        return true;
    }

    /**
     * 默认观测模式（{@code enforce=false}）下异步提交频控增量至有界队列，零阻塞上报热路径。
     */
    private void submitFrequencyIfObserveMode(boolean alreadyChecked, List<FrequencyUpdate> updates) {
        if (!alreadyChecked && frequencyCounter != null && !updates.isEmpty()) {
            frequencyCounter.submit(updates);
        }
    }

    private DynamicCollectorConfig.EffectiveFrequencyGuard effectiveFrequencyGuard() {
        DynamicCollectorConfig snapshot = (dynamicConfigService != null)
                ? dynamicConfigService.current()
                : DynamicCollectorConfig.defaultConfig(properties);
        return snapshot.effectiveFrequencyGuard(properties);
    }
}
