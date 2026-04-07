package com.echofeed.post.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * community-post 服务静态配置绑定类，与 Nacos {@code SERVICE_GROUP/community-post.yaml} 的 {@code echofeed.post.*} 一一对应。
 */
@Data
@Component
@ConfigurationProperties(prefix = "echofeed.post")
public class CommunityPostProperties {

    private KafkaConfig kafka = new KafkaConfig();
    private OutboxConfig outbox = new OutboxConfig();
    private MetricsProviderConfig metricsProvider = new MetricsProviderConfig();
    private NotifierConfig notifier = new NotifierConfig();
    private FeedConfig feed = new FeedConfig();
    private ScheduledPublishConfig scheduledPublish = new ScheduledPublishConfig();
    private ScoreConfig score = new ScoreConfig();
    private DashboardConfig dashboard = new DashboardConfig();
    private CommentsConfig comments = new CommentsConfig();

    @Data
    public static class KafkaConfig {
        private String postEventsTopic = "community.post.events";
        private int maxBufferedRecords = 10000;
        private int batchMaxBytes = 1048576;
        private int lingerMs = 10;
    }

    @Data
    public static class OutboxConfig {
        private boolean enabled = true;
        private Duration scanInterval = Duration.ofSeconds(2);
        private int batchSize = 100;
        private int maxRetries = 5;
        private Duration retryBackoff = Duration.ofSeconds(5);
    }

    @Data
    public static class MetricsProviderConfig {
        private String mode = "postgres";
        private Duration cacheTtl = Duration.ofSeconds(30);
        /**
         * 本地指标缓存最大条目数，防止全量重建或长尾流量导致内存无限增长
         */
        private int cacheMaxSize = 10_000;
    }

    @Data
    public static class NotifierConfig {
        private String provider = "noop";
    }

    @Data
    public static class FeedConfig {
        private boolean enabled = true;
        private boolean schedulerEnabled = false;
        private boolean consumerEnabled = false;
        private String defaultScene = "discover";
        private List<String> validScenes = new ArrayList<>(List.of("discover", "featured"));
        private String invertedKeyPattern = "community:feed:inverted:%s";
        private String postHashKeyPattern = "community:post:%d";
        private Duration rebuildInterval = Duration.ofHours(6);
        private Duration rebuildLockTtl = Duration.ofMinutes(10);
        private Duration tmpKeyTtl = Duration.ofMinutes(15);
        private int rebuildBatchSize = 500;
        private int pipelineFlushSize = 200;
        private Duration initialDelay = Duration.ofSeconds(30);
    }

    @Data
    public static class ScheduledPublishConfig {
        private boolean enabled = true;
        private Duration scanInterval = Duration.ofSeconds(5);
        private int batchSize = 50;
        private int workerConcurrency = 2;
        private Duration leaseDuration = Duration.ofSeconds(30);
        private Duration claimTimeout = Duration.ofSeconds(5);
        private Duration taskTimeout = Duration.ofSeconds(15);
        private int maxBatchesPerRun = 5;
        private Duration overdueWindow = Duration.ofHours(24);
    }

    @Data
    public static class ScoreConfig {
        private String scoringStartAt = "2026-01-01T00:00:00+08:00";
        private boolean batchEnabled = true;
        /**
         * 快照批次 RUNNING 状态僵死超时时长，超过后允许重新抢占恢复
         */
        private Duration batchRunningTimeout = Duration.ofMinutes(30);
        private List<Long> excludedSpaceIds = new ArrayList<>();
    }

    @Data
    public static class DashboardConfig {
        private int maxPageSize = 100;
    }

    @Data
    public static class CommentsConfig {
        private RateLimitConfig rateLimit = new RateLimitConfig();
        private int rootPageSize = 20;
        private int replyPageSize = 100;
        private int contentMaxCodepoints = 1000;
        private long cursorTtlSeconds = 900;
        private String cursorKeyId = "v1";
        private Map<String, String> cursorKeys = new LinkedHashMap<>(Map.of("v1", "dev-only-change-me-cursor-key-32c"));
        private int requestBodyMaxBytes = 65536;
        private long requestTimeoutMs = 4000;
        private long finalizeReserveMs = 500;
        private long writeLockTimeoutMs = 1000;
        private long statementTimeoutMs = 1000;
        private long opportunityLockTtlMs = 5000;
        private AuditConfig audit = new AuditConfig();
        private AuthConfig auth = new AuthConfig();
        private AdminConfig admin = new AdminConfig();
    }

    @Data
    public static class RateLimitConfig {
        private int createPerUserPerMinute = 10;
        private int likePerUserPerMinute = 120;
    }

    @Data
    public static class AuditConfig {
        private String provider = "local";
        private String policyVersion = "v1";
        private long totalTimeoutMs = 3000;
        private int maxInflightPerInstance = 32;
        private LocalAuditConfig local = new LocalAuditConfig();
        private HttpAuditConfig http = new HttpAuditConfig();
    }

    @Data
    public static class LocalAuditConfig {
        private boolean defaultAllow = true;
        private List<String> blockedWords = new ArrayList<>();
    }

    @Data
    public static class HttpAuditConfig {
        private String endpoint = "";
        private String apiKey = "";
        private long timeoutMs = 2000;
    }

    @Data
    public static class AuthConfig {
        private long timeoutMs = 1000;
        private Map<String, String> serviceCredentials = new LinkedHashMap<>(
                Map.of("community-gateway", "dev-only-change-me-internal-token")
        );
    }

    @Data
    public static class AdminConfig {
        private int maxPage = 1000;
        private int maxPageSize = 100;
        private int maxKeywordGraphemes = 100;
    }
}
