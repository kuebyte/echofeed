package com.echofeed.collector.manager;

import com.echofeed.collector.constant.FrequencyTimeWindow;
import com.echofeed.collector.enums.FrequencyDimension;
import io.github.kuebyte.base.security.context.UserContext;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * 基于单次反序列化后的事件节点列表提取分钟级频控计数增量（彻底消除二次 JSON 解析）。
 * <p>
 * 提取规则：
 * <ul>
 *     <li>UID 维度严格仅信任经 JWT 校验的 {@link UserContext#getUserId()}，绝不读取请求体中的未认证 user_id/uid/login_id；</li>
 *     <li>Device 维度按优先级读取顶层 {@code device_id} &gt; {@code properties.device_id} &gt; {@code properties.$device_id}；</li>
 *     <li>同一请求内按 {@code (dimension, member)} 合并累加有效对象事件条数作为 Delta，忽略非对象元素。</li>
 * </ul>
 */
@Slf4j
@Component
public class FrequencyEventExtractor {

    private static final int MAX_DEVICE_ID_UTF8_BYTES = 256;

    /**
     * 从单条已反序列化事件节点提取按北京时间自然分钟归桶的频控计数更新列表。
     */
    public List<FrequencyUpdate> extractSingle(
            Instant receivedAt,
            JsonNode event,
            UserContext userContext,
            BiFunction<String, FrequencyDimension, String> keyFor
    ) {
        if (event == null || !event.isObject()) {
            return Collections.emptyList();
        }
        return extractBatch(receivedAt, Collections.singletonList(event), userContext, keyFor);
    }

    /**
     * 从批量已反序列化事件节点列表提取按北京时间自然分钟归桶的频控计数更新列表。
     */
    public List<FrequencyUpdate> extractBatch(
            Instant receivedAt,
            List<JsonNode> events,
            UserContext userContext,
            BiFunction<String, FrequencyDimension, String> keyFor
    ) {
        if (events == null || events.isEmpty()) {
            return Collections.emptyList();
        }

        BiFunction<String, FrequencyDimension, String> keyResolver = (keyFor != null)
                ? keyFor
                : FrequencyTimeWindow::minuteKey;
        String minute = FrequencyTimeWindow.formatMinute(receivedAt);

        String verifiedUid = EventIdentitySanitizer.isAuthenticatedUser(userContext)
                ? normalizeUid(Long.toString(userContext.getUserId()))
                : "";

        Map<MemberKey, MutableCounter> aggregated = new LinkedHashMap<>();
        for (JsonNode message : events) {
            if (message == null || !message.isObject()) {
                continue;
            }
            JsonNode properties = message.get("properties");
            if (properties != null && !properties.isObject()) {
                properties = null;
            }
            String eventName = textualValue(message.get("event"));

            // UID 维度仅计入经 JWT 校验的真实用户 ID，游客绝不污染 UID 频控榜
            if (!verifiedUid.isEmpty()) {
                incrementCounter(aggregated, FrequencyDimension.UID, minute, verifiedUid, keyResolver);
            }

            // Device 维度按优先级读取：顶层 device_id > properties.device_id > properties.$device_id
            IdProbe deviceProbe = extractDeviceId(message, properties);
            if (isValidDeviceId(deviceProbe.value())) {
                incrementCounter(aggregated, FrequencyDimension.DEVICE_ID, minute, deviceProbe.value(), keyResolver);
                continue;
            }

            String appName = properties != null ? textualValue(properties.get("app_name")) : "";
            String platform = properties != null ? textualValue(properties.get("platform")) : "";
            if (deviceProbe.present()) {
                log.warn("app_name={} platform={} event={} 监控事件设备ID格式无效", appName, platform, eventName);
            } else if (verifiedUid.isEmpty()) {
                log.debug("app_name={} platform={} event={} 监控事件缺少用户ID与设备ID", appName, platform, eventName);
            }
        }

        List<FrequencyUpdate> updates = new ArrayList<>(aggregated.size());
        for (MutableCounter counter : aggregated.values()) {
            updates.add(counter.toUpdate());
        }
        return updates;
    }

    private static IdProbe extractDeviceId(JsonNode event, JsonNode properties) {
        IdProbe top = probeId(event.get("device_id"));
        if (top.present()) {
            return top;
        }
        if (properties != null) {
            IdProbe propDevice = probeId(properties.get("device_id"));
            if (propDevice.present()) {
                return propDevice;
            }
            return probeId(properties.get("$device_id"));
        }
        return IdProbe.ABSENT;
    }

    /**
     * 读取原始 JSON 字符串或无符号整数标识，避免浮点/科学计数法导致精度失真。
     */
    private static IdProbe probeId(JsonNode raw) {
        if (raw == null || raw.isMissingNode() || raw.isNull()) {
            return IdProbe.ABSENT;
        }
        if (raw.isTextual()) {
            String trimmed = raw.asText().trim();
            return trimmed.isEmpty() ? IdProbe.ABSENT : new IdProbe(trimmed, true);
        }
        if (raw.isIntegralNumber()) {
            String text = raw.asText();
            if (isAllAsciiDigits(text)) {
                return new IdProbe(text, true);
            }
            return new IdProbe("", true);
        }
        // 布尔值、浮点数、对象或数组均视为存在但格式无效
        return new IdProbe("", true);
    }

    /**
     * 规范化正整数十进制 UID（去除前导零，非纯数字或全零返回空串）。
     */
    static String normalizeUid(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        int idx = 0;
        while (idx < trimmed.length() && trimmed.charAt(idx) == '0') {
            idx++;
        }
        String stripped = trimmed.substring(idx);
        if (stripped.isEmpty() || !isAllAsciiDigits(stripped)) {
            return "";
        }
        return stripped;
    }

    /**
     * 校验设备 ID 合法性（非空、UTF-8 长度 <= 256 字节、不含空白字符或控制字符）。
     */
    static boolean isValidDeviceId(String id) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        if (id.getBytes(StandardCharsets.UTF_8).length > MAX_DEVICE_ID_UTF8_BYTES) {
            return false;
        }
        for (int i = 0; i < id.length(); ) {
            int cp = id.codePointAt(i);
            if (Character.isWhitespace(cp) || Character.isISOControl(cp) || Character.getType(cp) == Character.CONTROL) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }

    private static boolean isAllAsciiDigits(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static String textualValue(JsonNode node) {
        return (node != null && node.isTextual()) ? node.asText() : "";
    }

    private static void incrementCounter(
            Map<MemberKey, MutableCounter> aggregated,
            FrequencyDimension dimension,
            String minute,
            String member,
            BiFunction<String, FrequencyDimension, String> keyResolver
    ) {
        MemberKey key = new MemberKey(dimension, member);
        MutableCounter existing = aggregated.get(key);
        if (existing != null) {
            existing.delta++;
            return;
        }
        aggregated.put(key, new MutableCounter(dimension, minute, keyResolver.apply(minute, dimension), member, 1L));
    }

    private record IdProbe(String value, boolean present) {
        private static final IdProbe ABSENT = new IdProbe("", false);
    }

    private record MemberKey(FrequencyDimension dimension, String member) {
    }

    private static final class MutableCounter {
        private final FrequencyDimension dimension;
        private final String minute;
        private final String key;
        private final String member;
        private long delta;

        private MutableCounter(FrequencyDimension dimension, String minute, String key, String member, long delta) {
            this.dimension = dimension;
            this.minute = minute;
            this.key = key;
            this.member = member;
            this.delta = delta;
        }

        private FrequencyUpdate toUpdate() {
            return new FrequencyUpdate(dimension, minute, key, member, delta);
        }
    }
}
