package com.echofeed.collector.config;

import com.echofeed.collector.constant.CollectorConstants;
import com.echofeed.collector.constant.FrequencyTimeWindow;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * event-collector 静态业务配置属性（绑定前缀：{@code echofeed.collector}），
 * 对应 Nacos {@code SERVICE_GROUP/event-collector.yaml} 配置结构并启用 JSR-303 启动期校验。
 */
@Data
@Validated
@ConfigurationProperties(prefix = "echofeed.collector")
public class EventCollectorProperties {

    /**
     * 单次上报 HTTP 请求体最大允许字节数（默认 10 MiB，观测与拦截全模式统一生效）
     */
    @Positive(message = "echofeed.collector.max-request-body-bytes 必须大于 0")
    private int maxRequestBodyBytes = CollectorConstants.MAX_REQUEST_BODY_BYTES;

    @Valid
    @NotNull
    private Auth auth = new Auth();

    @Valid
    @NotNull
    private Kafka kafka = new Kafka();

    @Valid
    @NotNull
    private MarkingFrequency markingFrequency = new MarkingFrequency();

    @Valid
    @NotNull
    private Cors cors = new Cors();

    /**
     * 返回规范化后的单次请求体最大字节上限（非正配置回退默认 10 MiB）。
     */
    public int effectiveMaxRequestBodyBytes() {
        return maxRequestBodyBytes > 0 ? maxRequestBodyBytes : CollectorConstants.MAX_REQUEST_BODY_BYTES;
    }

    /**
     * 可选 JWT 鉴权与降级静态策略配置。
     */
    @Data
    public static class Auth {

        /**
         * 携带非法/过期 JWT 时是否拒绝返回 401（可被 dcc-event-collector.yaml 的 auth_policy.reject_invalid_token 热更新覆盖）
         */
        private boolean rejectInvalidToken = false;

        /**
         * 未携带 Authorization 请求头时是否允许按游客匿名上报（默认 true）
         */
        private boolean allowAnonymous = true;

        /**
         * 是否强制通过 OpenFeign 调用 account-service 远端 /api/v1/user/verifyToken 实时校验（默认 false，优先本地 HS256 验签）
         */
        private boolean verifyRemote = false;
    }

    /**
     * Kafka 多 Topic 异步批量生产者配置。
     */
    @Data
    public static class Kafka {

        @Valid
        @NotNull
        private Topics topics = new Topics();

        /**
         * 单批次异步发送统一等待确认的超时毫秒数（默认 5000ms）
         */
        @Positive(message = "echofeed.collector.kafka.send-timeout-ms 必须大于 0")
        private long sendTimeoutMs = 5_000L;

        /**
         * 静态默认四类埋点 Kafka Topic 配置（运行期可由 dcc-event-collector.yaml 覆盖）。
         */
        @Data
        public static class Topics {
            @NotBlank(message = "echofeed.collector.kafka.topics.community 不能为空")
            private String community = CollectorConstants.TOPIC_COMMUNITY;

            @NotBlank(message = "echofeed.collector.kafka.topics.duration 不能为空")
            private String duration = CollectorConstants.TOPIC_DURATION;

            @NotBlank(message = "echofeed.collector.kafka.topics.general 不能为空")
            private String general = CollectorConstants.TOPIC_GENERAL;

            @NotBlank(message = "echofeed.collector.kafka.topics.user-profile 不能为空")
            private String userProfile = CollectorConstants.TOPIC_USER_PROFILE;
        }
    }

    /**
     * 分钟级高频埋点统计与 Top500 Redis 频控配置。
     */
    @Data
    public static class MarkingFrequency {

        private boolean enabled = true;

        /**
         * 异步频控队列有界容量（0 表示禁用异步频控存储）
         */
        @Min(value = 0, message = "echofeed.collector.marking-frequency.queue-capacity 不能为负数")
        private int queueCapacity = 4096;

        /**
         * 每次 Pipeline 批量刷盘从队列拉取的最大计数条数
         */
        @Positive(message = "echofeed.collector.marking-frequency.drain-batch-size 必须大于 0")
        private int drainBatchSize = 64;

        /**
         * 优雅停机等待在途异步刷盘任务完成的最大毫秒数
         */
        @Positive(message = "echofeed.collector.marking-frequency.shutdown-drain-timeout-ms 必须大于 0")
        private long shutdownDrainTimeoutMs = 5_000L;

        @NotBlank(message = "echofeed.collector.marking-frequency.uid-key-prefix 不能为空")
        private String uidKeyPrefix = FrequencyTimeWindow.DEFAULT_UID_KEY_PREFIX;

        @NotBlank(message = "echofeed.collector.marking-frequency.device-key-prefix 不能为空")
        private String deviceKeyPrefix = FrequencyTimeWindow.DEFAULT_DEVICE_KEY_PREFIX;

        @NotNull(message = "echofeed.collector.marking-frequency.key-ttl 不能为空")
        private Duration keyTtl = FrequencyTimeWindow.RETENTION;

        @Positive(message = "echofeed.collector.marking-frequency.top-limit 必须大于 0")
        private int topLimit = FrequencyTimeWindow.DEFAULT_TOP_LIMIT;

        /**
         * 校验分钟级 Key 保留时长必须为正值。
         */
        @AssertTrue(message = "echofeed.collector.marking-frequency.key-ttl 必须为正时长")
        public boolean isKeyTtlPositive() {
            return keyTtl == null || (!keyTtl.isZero() && !keyTtl.isNegative());
        }

        /**
         * 返回规范化后的 UID 维度 Redis Key 前缀。
         */
        public String effectiveUidKeyPrefix() {
            return (uidKeyPrefix != null && !uidKeyPrefix.isBlank())
                    ? uidKeyPrefix.trim()
                    : FrequencyTimeWindow.DEFAULT_UID_KEY_PREFIX;
        }

        /**
         * 返回规范化后的 Device 维度 Redis Key 前缀。
         */
        public String effectiveDeviceKeyPrefix() {
            return (deviceKeyPrefix != null && !deviceKeyPrefix.isBlank())
                    ? deviceKeyPrefix.trim()
                    : FrequencyTimeWindow.DEFAULT_DEVICE_KEY_PREFIX;
        }

        /**
         * 返回规范化后的分钟级 ZSET 过期秒数（缺省或非正时回退 24 小时）。
         */
        public long effectiveKeyTtlSeconds() {
            if (keyTtl == null || keyTtl.isZero() || keyTtl.isNegative()) {
                return FrequencyTimeWindow.RETENTION.toSeconds();
            }
            return Math.max(1L, keyTtl.toSeconds());
        }

        /**
         * 返回规范化后的 TopN 上限（缺省或非正时回退 500）。
         */
        public int effectiveTopLimit() {
            return topLimit > 0 ? topLimit : FrequencyTimeWindow.DEFAULT_TOP_LIMIT;
        }

        /**
         * 返回规范化后的单批 Pipeline 刷盘条数上限。
         */
        public int effectiveDrainBatchSize() {
            return drainBatchSize > 0 ? drainBatchSize : 64;
        }

        /**
         * 返回规范化后的停机等待排空超时毫秒数。
         */
        public long effectiveShutdownDrainTimeoutMs() {
            return shutdownDrainTimeoutMs > 0L ? shutdownDrainTimeoutMs : 5_000L;
        }
    }

    /**
     * 跨域访问白名单模式配置（配合 allowCredentials=true 按请求 Origin 精确回显）。
     */
    @Data
    public static class Cors {

        @NotNull
        private List<String> allowedOriginPatterns = new ArrayList<>(List.of("*"));

        /**
         * 返回有效的允许源模式列表（缺省回退为通配模式 "*"，由 Spring CorsFilter 精确回显请求 Origin）。
         */
        public List<String> effectiveAllowedOriginPatterns() {
            if (allowedOriginPatterns == null || allowedOriginPatterns.isEmpty()) {
                return List.of("*");
            }
            List<String> valid = allowedOriginPatterns.stream()
                    .filter(p -> p != null && !p.isBlank())
                    .map(String::trim)
                    .toList();
            return valid.isEmpty() ? List.of("*") : valid;
        }
    }
}
