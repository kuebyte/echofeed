package com.echofeed.collector.service;

import com.echofeed.collector.config.DynamicCollectorConfig;
import com.echofeed.collector.config.DynamicCollectorConfigService;
import com.echofeed.collector.config.EventCollectorProperties;
import com.echofeed.collector.manager.EventIdentitySanitizer;
import com.echofeed.collector.metrics.CollectorMetrics;
import com.echofeed.collector.mq.EventTopicProducer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 埋点事件动态 Topic 路由与 Kafka 批量异步投递服务。
 * <p>
 * 批量上报按目标 Topic 归组后通过 {@link EventTopicProducer#produceBatch(String, List)} 并发异步提交，
 * 重试与批打包统一交由 Spring Kafka 生产者原生配置（{@code retries}/{@code delivery.timeout.ms}/{@code linger.ms}/{@code batch.size}）处理。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventCollectorService {

    private final EventTopicProducer producer;
    private final EventIdentitySanitizer identitySanitizer;
    private final ObjectMapper objectMapper;
    private final EventCollectorProperties properties;
    private final DynamicCollectorConfigService dynamicConfigService;
    private final CollectorMetrics metrics;

    /**
     * 上报单条埋点事件（按动态配置分流至唯一目标 Topic 并异步投递）。
     */
    public void reportSingle(JsonNode event) {
        String msg = serializeEvent(event);
        DynamicCollectorConfig.EffectiveRouting routing = effectiveRouting();
        String topic = resolveTopic(event, routing);
        deliverBatch(topic, List.of(msg));
        logSingleEventDebug(event, topic);
    }

    /**
     * 批量上报埋点事件：混合批次逐条按路由规则归组，并按通用 -&gt; 社区 -&gt; 用户画像顺序分 Topic 批量并发异步投递。
     */
    public void reportBatch(List<JsonNode> events) {
        if (events == null || events.isEmpty()) {
            return;
        }

        DynamicCollectorConfig.EffectiveRouting routing = effectiveRouting();
        List<String> topicOrder = List.of(
                routing.generalTopic(),
                routing.communityTopic(),
                routing.userProfileTopic()
        );
        Map<String, List<String>> messagesByTopic = new LinkedHashMap<>();
        for (JsonNode event : events) {
            String msg;
            try {
                msg = serializeEvent(event);
            } catch (Exception ex) {
                log.error("批量埋点事件序列化失败，已跳过该条: {}", ex.getMessage());
                continue;
            }
            String topic = resolveTopic(event, routing);
            messagesByTopic.computeIfAbsent(topic, k -> new ArrayList<>()).add(msg);
        }

        // 按通用、社区、用户画像顺序分 Topic 批量异步提交；单 Topic 存在失败仅记日志与指标，不阻塞其余 Topic
        Set<String> sentTopics = new LinkedHashSet<>();
        for (String topic : topicOrder) {
            if (!sentTopics.add(topic)) {
                continue;
            }
            List<String> topicMessages = messagesByTopic.get(topic);
            if (topicMessages == null || topicMessages.isEmpty()) {
                continue;
            }
            deliverBatch(topic, topicMessages);
        }
        logBatchEventsDebug(events);
    }

    /**
     * 批量上报页面停留时长事件：全部无条件批量并发投递至配置的 duration Topic（不按 scene/type 分流）。
     */
    public void reportDurationBatch(List<JsonNode> events) {
        if (events == null || events.isEmpty()) {
            return;
        }

        DynamicCollectorConfig.EffectiveRouting routing = effectiveRouting();
        String durationTopic = routing.durationTopic();
        List<String> serializedMessages = new ArrayList<>(events.size());
        int serializeFailed = 0;

        for (int index = 0; index < events.size(); index++) {
            try {
                serializedMessages.add(serializeEvent(events.get(index)));
            } catch (Exception ex) {
                serializeFailed++;
                log.error("页面停留时长埋点事件序列化失败: index={}, err={}", index, ex.getMessage());
            }
        }

        EventTopicProducer.BatchPublishResult result = deliverBatch(durationTopic, serializedMessages);
        int totalFailed = serializeFailed + result.failureCount();
        if (totalFailed > 0) {
            log.warn("页面停留时长批量投递存在失败: topic={}, count={}, failed={}",
                    durationTopic, events.size(), totalFailed);
        } else if (log.isDebugEnabled()) {
            log.debug("页面停留时长批量投递完成: topic={}, count={}, failed=0", durationTopic, events.size());
        }
    }

    /**
     * 按动态配置为单条普通埋点事件选择唯一 Kafka Topic：
     * <ol>
     *     <li>顶层字符串 {@code type} 精确命中 {@code profile_types}（区分大小写）→ {@code user_profile} Topic；</li>
     *     <li>解析后的 {@code scene}（顶层 {@code scene} 优先，缺省回退 {@code properties.scene}）命中 {@code community_scenes} → {@code community} Topic；</li>
     *     <li>其余事件（含 {@code null} 或非对象事件）统一落入 {@code general} Topic。</li>
     * </ol>
     */
    public String resolveTopic(JsonNode event, DynamicCollectorConfig.EffectiveRouting routing) {
        if (event instanceof ObjectNode obj) {
            JsonNode typeNode = obj.get("type");
            if (typeNode != null && typeNode.isTextual()) {
                String markingType = typeNode.asText();
                if (!markingType.isEmpty() && routing.profileTypes().contains(markingType)) {
                    log.debug("埋点命中用户画像路由: type={}, topic={}", markingType, routing.userProfileTopic());
                    return routing.userProfileTopic();
                }
            }
        }
        String scene = identitySanitizer.resolveScene(event);
        if (!scene.isEmpty() && routing.communityScenes().contains(scene)) {
            return routing.communityTopic();
        }
        return routing.generalTopic();
    }

    /**
     * 获取当前生效的动态路由配置快照。
     */
    public DynamicCollectorConfig.EffectiveRouting effectiveRouting() {
        DynamicCollectorConfig snapshot = (dynamicConfigService != null)
                ? dynamicConfigService.current()
                : DynamicCollectorConfig.defaultConfig(properties);
        return snapshot.effectiveRouting(properties);
    }

    private EventTopicProducer.BatchPublishResult deliverBatch(String topic, List<String> messages) {
        if (messages == null || messages.isEmpty()) {
            return EventTopicProducer.BatchPublishResult.EMPTY;
        }
        if (producer == null) {
            metrics.recordEventsDelivered(topic, 0, messages.size());
            log.error("Kafka 生产者未配置，无法投递埋点事件: topic={}, count={}", topic, messages.size());
            return new EventTopicProducer.BatchPublishResult(
                    messages.size(), 0, messages.size(),
                    new IllegalStateException("Kafka 生产者未配置: " + topic)
            );
        }
        EventTopicProducer.BatchPublishResult result = producer.produceBatch(topic, messages);
        if (result == null) {
            metrics.recordEventsDelivered(topic, 0, messages.size());
            return new EventTopicProducer.BatchPublishResult(messages.size(), 0, messages.size(), null);
        }
        metrics.recordEventsDelivered(topic, result.successCount(), result.failureCount());
        return result;
    }

    private String serializeEvent(JsonNode event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception ex) {
            log.error("序列化埋点事件 JSON 失败: {}", ex.getMessage());
            throw new IllegalStateException("序列化埋点事件失败", ex);
        }
    }

    private void logSingleEventDebug(JsonNode event, String topic) {
        if (!log.isDebugEnabled() || !(event instanceof ObjectNode obj)) {
            return;
        }
        String userId = stringifyNode(obj.get("user_id"));
        String deviceId = stringifyNode(obj.get("device_id"));
        String scene = identitySanitizer.resolveScene(obj);
        String eventName = stringifyNode(obj.get("event"));
        String markingType = (obj.get("type") != null && obj.get("type").isTextual()) ? obj.get("type").asText() : "";
        String appName = "";
        String pageName = "";
        JsonNode props = obj.get("properties");
        if (props != null && props.isObject()) {
            appName = stringifyNode(props.get("app_name"));
            pageName = stringifyNode(props.get("page_name"));
        }
        log.debug("单条埋点投递完成: topic={}, user_id={}, device_id={}, app_name={}, page_name={}, scene={}, event={}, type={}",
                topic, userId, deviceId, appName, pageName, scene, eventName, markingType);
    }

    private void logBatchEventsDebug(List<JsonNode> events) {
        if (!log.isDebugEnabled()) {
            return;
        }
        List<String> summaries = new ArrayList<>(events.size());
        for (JsonNode event : events) {
            if (event instanceof ObjectNode obj) {
                String userId = stringifyNode(obj.get("user_id"));
                String deviceId = stringifyNode(obj.get("device_id"));
                String scene = identitySanitizer.resolveScene(obj);
                String eventName = stringifyNode(obj.get("event"));
                String markingType = (obj.get("type") != null && obj.get("type").isTextual()) ? obj.get("type").asText() : "";
                summaries.add("{user_id=" + userId + ", device_id=" + deviceId
                        + ", scene=" + scene + ", event=" + eventName + ", type=" + markingType + "}");
            }
        }
        log.debug("批量埋点投递完成: count={}, data={}", summaries.size(), summaries);
    }

    private static String stringifyNode(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        return node.asText();
    }
}
