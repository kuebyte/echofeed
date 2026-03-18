package com.echofeed.collector.config;

import com.echofeed.collector.constant.CollectorConstants;
import com.echofeed.collector.constant.FrequencyTimeWindow;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * event-collector 动态热更新配置模型（对应 Nacos {@code DYNAMIC_GROUP/dcc-event-collector.yaml}，
 * 绑定前缀 {@code echofeed.dcc.collector}）。
 * <p>
 * 由 {@link DynamicCollectorConfigService} 在启动及收到 {@code EnvironmentChangeEvent} 时通过 Spring Boot
 * {@code Binder} 松散绑定并执行 Jakarta Bean Validation 预校验后原子发布；若收到负数重试次数、
 * 负数限流阈值或开启拦截却将两项上限均置为 0 的非法配置，将拒绝覆盖并保留上一份合法快照。
 */
@Data
@ConfigurationProperties(prefix = DynamicCollectorConfigService.CONFIG_PREFIX)
public class DynamicCollectorConfig {

    @Valid
    private RoutingConfig routing;

    @Valid
    private FrequencyGuardConfig frequencyGuard;

    @Valid
    private AuthPolicyConfig authPolicy;

    public DynamicCollectorConfig() {
        this.routing = new RoutingConfig();
        this.frequencyGuard = new FrequencyGuardConfig();
        this.authPolicy = new AuthPolicyConfig();
    }

    public DynamicCollectorConfig(
            RoutingConfig routing,
            FrequencyGuardConfig frequencyGuard,
            AuthPolicyConfig authPolicy
    ) {
        this.routing = routing != null ? routing : new RoutingConfig();
        this.frequencyGuard = frequencyGuard != null ? frequencyGuard : new FrequencyGuardConfig();
        this.authPolicy = authPolicy != null ? authPolicy : new AuthPolicyConfig();
        ensureSectionsInitialized();
        validate();
    }

    /**
     * 确保各子配置段均为非空对象，避免局部置空 YAML 触发空指针。
     */
    void ensureSectionsInitialized() {
        if (this.routing == null) {
            this.routing = new RoutingConfig();
        }
        if (this.routing.getTopics() == null) {
            this.routing.setTopics(new TopicsConfig());
        }
        if (this.frequencyGuard == null) {
            this.frequencyGuard = new FrequencyGuardConfig();
        }
        if (this.authPolicy == null) {
            this.authPolicy = new AuthPolicyConfig();
        }
    }

    /**
     * 构造内置默认动态配置快照（默认仅监控不拦截，支持 discover/featured 社区分流）。
     */
    public static DynamicCollectorConfig defaultConfig() {
        return defaultConfig(null);
    }

    /**
     * 结合静态配置构造内置默认动态配置快照。
     */
    public static DynamicCollectorConfig defaultConfig(EventCollectorProperties staticProps) {
        TopicsConfig topics = new TopicsConfig(
                firstNonBlank(staticProps != null ? staticProps.getKafka().getTopics().getCommunity() : null, CollectorConstants.TOPIC_COMMUNITY),
                firstNonBlank(staticProps != null ? staticProps.getKafka().getTopics().getDuration() : null, CollectorConstants.TOPIC_DURATION),
                firstNonBlank(staticProps != null ? staticProps.getKafka().getTopics().getGeneral() : null, CollectorConstants.TOPIC_GENERAL),
                firstNonBlank(staticProps != null ? staticProps.getKafka().getTopics().getUserProfile() : null, CollectorConstants.TOPIC_USER_PROFILE)
        );
        RoutingConfig routing = new RoutingConfig(
                CollectorConstants.DEFAULT_COMMUNITY_SCENES,
                topics,
                CollectorConstants.DEFAULT_PROFILE_TYPES,
                CollectorConstants.DEFAULT_MAX_SEND_ATTEMPTS
        );
        int topLimit = staticProps != null
                ? staticProps.getMarkingFrequency().effectiveTopLimit()
                : FrequencyTimeWindow.DEFAULT_TOP_LIMIT;
        FrequencyGuardConfig guard = new FrequencyGuardConfig(
                false,
                CollectorConstants.DEFAULT_MAX_EVENTS_PER_MINUTE,
                CollectorConstants.DEFAULT_MAX_DEVICE_EVENTS_PER_MINUTE,
                topLimit,
                Collections.emptyList()
        );
        return new DynamicCollectorConfig(routing, guard, new AuthPolicyConfig(null));
    }

    /**
     * 校验关键动态配置项，防止非法配置覆盖线上生效快照。
     */
    public void validate() {
        if (routing != null && routing.maxSendAttempts != null && routing.maxSendAttempts < 0) {
            throw new IllegalArgumentException("routing.max_send_attempts 不能为负数");
        }
        if (frequencyGuard != null) {
            if (frequencyGuard.maxEventsPerMinute != null && frequencyGuard.maxEventsPerMinute < 0L) {
                throw new IllegalArgumentException("frequency_guard.max_events_per_minute 不能为负数");
            }
            if (frequencyGuard.maxDeviceEventsPerMinute != null && frequencyGuard.maxDeviceEventsPerMinute < 0L) {
                throw new IllegalArgumentException("frequency_guard.max_device_events_per_minute 不能为负数");
            }
            if (frequencyGuard.topLimit != null && frequencyGuard.topLimit < 0) {
                throw new IllegalArgumentException("frequency_guard.top_limit 不能为负数");
            }
            if (!frequencyGuard.isEnforceLimitsConfigured()) {
                throw new IllegalArgumentException("开启 frequency_guard.enforce 时至少配置一项每分钟上限");
            }
        }
    }

    /**
     * 返回带默认值兜底的生效路由配置（静态默认值用于局部 YAML 覆盖时的缺省回退）。
     */
    public EffectiveRouting effectiveRouting(EventCollectorProperties staticProps) {
        RoutingConfig r = routing != null ? routing : new RoutingConfig();
        TopicsConfig t = r.topics != null ? r.topics : new TopicsConfig();

        List<String> scenes = cleanStringList(r.communityScenes);
        if (scenes.isEmpty()) {
            scenes = CollectorConstants.DEFAULT_COMMUNITY_SCENES;
        }
        List<String> profileTypes = cleanStringList(r.profileTypes);
        if (profileTypes.isEmpty()) {
            profileTypes = CollectorConstants.DEFAULT_PROFILE_TYPES;
        }

        String defaultCommunity = staticProps != null ? staticProps.getKafka().getTopics().getCommunity() : null;
        String defaultDuration = staticProps != null ? staticProps.getKafka().getTopics().getDuration() : null;
        String defaultGeneral = staticProps != null ? staticProps.getKafka().getTopics().getGeneral() : null;
        String defaultUserProfile = staticProps != null ? staticProps.getKafka().getTopics().getUserProfile() : null;

        String communityTopic = firstNonBlank(t.community, defaultCommunity, CollectorConstants.TOPIC_COMMUNITY);
        String durationTopic = firstNonBlank(t.duration, defaultDuration, CollectorConstants.TOPIC_DURATION);
        String generalTopic = firstNonBlank(t.general, defaultGeneral, CollectorConstants.TOPIC_GENERAL);
        String userProfileTopic = firstNonBlank(t.userProfile, defaultUserProfile, CollectorConstants.TOPIC_USER_PROFILE);

        int maxAttempts = (r.maxSendAttempts != null && r.maxSendAttempts > 0)
                ? r.maxSendAttempts
                : CollectorConstants.DEFAULT_MAX_SEND_ATTEMPTS;

        return new EffectiveRouting(
                scenes,
                communityTopic,
                durationTopic,
                generalTopic,
                userProfileTopic,
                profileTypes,
                maxAttempts
        );
    }

    /**
     * 返回带默认值兜底的生效频控配置。
     */
    public EffectiveFrequencyGuard effectiveFrequencyGuard(EventCollectorProperties staticProps) {
        FrequencyGuardConfig g = frequencyGuard != null ? frequencyGuard : new FrequencyGuardConfig();
        boolean enforce = Boolean.TRUE.equals(g.enforce);
        long maxUid = (g.maxEventsPerMinute != null && g.maxEventsPerMinute > 0L)
                ? g.maxEventsPerMinute
                : CollectorConstants.DEFAULT_MAX_EVENTS_PER_MINUTE;
        long maxDevice = (g.maxDeviceEventsPerMinute != null && g.maxDeviceEventsPerMinute > 0L)
                ? g.maxDeviceEventsPerMinute
                : CollectorConstants.DEFAULT_MAX_DEVICE_EVENTS_PER_MINUTE;
        int defaultTopLimit = staticProps != null
                ? staticProps.getMarkingFrequency().effectiveTopLimit()
                : FrequencyTimeWindow.DEFAULT_TOP_LIMIT;
        int topLimit = (g.topLimit != null && g.topLimit > 0) ? g.topLimit : defaultTopLimit;
        List<String> whitelist = cleanStringList(g.whitelistUids);
        return new EffectiveFrequencyGuard(enforce, maxUid, maxDevice, topLimit, whitelist);
    }

    /**
     * 返回生效的非法 Token 拒绝策略（动态配置显式设置时优先，否则回退静态配置）。
     */
    public boolean effectiveRejectInvalidToken(boolean staticDefault) {
        if (authPolicy != null && authPolicy.rejectInvalidToken != null) {
            return authPolicy.rejectInvalidToken;
        }
        return staticDefault;
    }

    private static List<String> cleanStringList(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> result = new ArrayList<>(raw.size());
        for (String item : raw) {
            if (item != null && !item.isBlank()) {
                result.add(item.trim());
            }
        }
        return Collections.unmodifiableList(result);
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return "";
    }

    /**
     * 动态路由配置段（兼容 kebab-case / snake_case / camelCase 松散绑定）。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RoutingConfig {
        private List<String> communityScenes;
        @Valid
        private TopicsConfig topics = new TopicsConfig();
        private List<String> profileTypes;
        /**
         * 兼容存量 Nacos 动态 YAML 字段（实际投递重试交由 Spring Kafka 原生 retries / delivery.timeout.ms 控制）
         */
        @Min(value = 0, message = "routing.max_send_attempts 不能为负数")
        private Integer maxSendAttempts;
    }

    /**
     * 动态 Kafka Topic 映射段。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TopicsConfig {
        private String community;
        private String duration;
        private String general;
        private String userProfile;
    }

    /**
     * 动态频控防刷配置段。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FrequencyGuardConfig {
        private Boolean enforce;
        @Min(value = 0, message = "frequency_guard.max_events_per_minute 不能为负数")
        private Long maxEventsPerMinute;
        @Min(value = 0, message = "frequency_guard.max_device_events_per_minute 不能为负数")
        private Long maxDeviceEventsPerMinute;
        @Min(value = 0, message = "frequency_guard.top_limit 不能为负数")
        private Integer topLimit;
        private List<String> whitelistUids;

        /**
         * 跨字段预校验：开启拦截模式时不得将用户与设备两项每分钟上限同时置为 0。
         */
        @JsonIgnore
        @AssertTrue(message = "开启 frequency_guard.enforce 时至少配置一项每分钟上限")
        public boolean isEnforceLimitsConfigured() {
            return !(Boolean.TRUE.equals(enforce)
                    && Long.valueOf(0L).equals(maxEventsPerMinute)
                    && Long.valueOf(0L).equals(maxDeviceEventsPerMinute));
        }
    }

    /**
     * 动态鉴权策略热更新段。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AuthPolicyConfig {
        private Boolean rejectInvalidToken;
    }

    /**
     * 规范化后的生效路由快照。
     */
    public record EffectiveRouting(
            List<String> communityScenes,
            String communityTopic,
            String durationTopic,
            String generalTopic,
            String userProfileTopic,
            List<String> profileTypes,
            int maxSendAttempts
    ) {
    }

    /**
     * 规范化后的生效频控快照。
     */
    public record EffectiveFrequencyGuard(
            boolean enforce,
            long maxEventsPerMinute,
            long maxDeviceEventsPerMinute,
            int topLimit,
            List<String> whitelistUids
    ) {
        /**
         * 判断指定用户 ID 是否在频控白名单中。
         */
        public boolean isWhitelistedUid(String uid) {
            if (uid == null || uid.isBlank() || whitelistUids == null || whitelistUids.isEmpty()) {
                return false;
            }
            return whitelistUids.contains(uid.trim());
        }
    }
}
