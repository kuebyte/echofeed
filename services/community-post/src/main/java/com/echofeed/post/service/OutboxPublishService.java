package com.echofeed.post.service;

import io.github.kuebyte.base.redis.DistributedLockHelper;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.constant.PostRedisKeys;
import com.echofeed.post.entity.EventOutboxEntity;
import com.echofeed.post.entity.PostPublishEventOutboxEntity;
import com.echofeed.post.mapper.EventOutboxMapper;
import com.echofeed.post.mapper.PostPublishEventOutboxMapper;
import com.echofeed.post.mq.PostEventPublisher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.InetAddress;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Outbox 事件异步投递服务：
 * <ul>
 *     <li>轮询 {@code tbl_post_publish_event_outbox}（带 {@code FOR UPDATE SKIP LOCKED}、{@code lease_owner} 围栏及最大重试死信保护）；</li>
 *     <li>轮询 {@code event_outbox}（带 Redisson Watchdog 分布式锁防多副本重发，按 {@code post_id} 分区保序）。</li>
 * </ul>
 */
@Slf4j
@Service
public class OutboxPublishService {

    private static final long OUTBOX_LEASE_SECONDS = 30L;

    public record DispatchReport(
            int publishOutboxDelivered,
            int publishOutboxRetried,
            int publishOutboxDeadLettered,
            int fallbackDelivered,
            int fallbackRetried
    ) {
    }

    private final PostPublishEventOutboxMapper publishOutboxMapper;
    private final EventOutboxMapper eventOutboxMapper;
    private final PostEventPublisher eventPublisher;
    private final CommunityPostProperties properties;
    private final DistributedLockHelper distributedLockHelper;
    private final ObjectMapper objectMapper;
    private final String leaseOwner;

    @Autowired
    public OutboxPublishService(
            PostPublishEventOutboxMapper publishOutboxMapper,
            EventOutboxMapper eventOutboxMapper,
            PostEventPublisher eventPublisher,
            CommunityPostProperties properties,
            ObjectProvider<DistributedLockHelper> lockHelperProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        this(
                publishOutboxMapper,
                eventOutboxMapper,
                eventPublisher,
                properties,
                lockHelperProvider != null ? lockHelperProvider.getIfAvailable() : null,
                objectMapperProvider != null ? objectMapperProvider.getIfAvailable(ObjectMapper::new) : new ObjectMapper()
        );
    }

    public OutboxPublishService(
            PostPublishEventOutboxMapper publishOutboxMapper,
            EventOutboxMapper eventOutboxMapper,
            PostEventPublisher eventPublisher,
            CommunityPostProperties properties,
            DistributedLockHelper distributedLockHelper,
            ObjectMapper objectMapper
    ) {
        this.publishOutboxMapper = publishOutboxMapper;
        this.eventOutboxMapper = eventOutboxMapper;
        this.eventPublisher = eventPublisher;
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.distributedLockHelper = distributedLockHelper;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.leaseOwner = buildLeaseOwner();
    }

    public String getLeaseOwner() {
        return leaseOwner;
    }

    /**
     * 执行单轮双发件箱扫描派发。
     */
    public DispatchReport runOnce() {
        CommunityPostProperties.OutboxConfig cfg = properties.getOutbox();
        int batchSize = Math.max(cfg.getBatchSize(), 1);
        int maxRetries = Math.max(cfg.getMaxRetries(), 1);
        long baseBackoffSec = cfg.getRetryBackoff() != null && cfg.getRetryBackoff().toSeconds() > 0L
                ? cfg.getRetryBackoff().toSeconds()
                : 5L;

        long nowSec = Instant.now().getEpochSecond();

        // 1. 派发 tbl_post_publish_event_outbox（支持租约围栏 + 超过最大重试次数自动转入死信终态并告警）
        int pubDelivered = 0;
        int pubRetried = 0;
        int pubDeadLettered = 0;
        List<PostPublishEventOutboxEntity> pubEvents = publishOutboxMapper.claimDueEvents(
                nowSec, leaseOwner, nowSec + OUTBOX_LEASE_SECONDS, batchSize, maxRetries);
        if (pubEvents != null) {
            for (PostPublishEventOutboxEntity item : pubEvents) {
                if (item == null || item.getId() == null) {
                    continue;
                }
                int attempt = item.getAttemptCount() != null ? item.getAttemptCount() : 1;
                try {
                    String topic = (item.getTopic() != null && !item.getTopic().isBlank())
                            ? item.getTopic()
                            : eventPublisher.getTopic();
                    String key = resolvePartitionKey(item.getPostId(), item.getPayload(), item.getEventKey(), item.getId());
                    boolean sent = eventPublisher.sendRawSync(topic, key, item.getPayload());
                    long doneSec = Instant.now().getEpochSecond();
                    if (sent) {
                        publishOutboxMapper.markDelivered(item.getId(), leaseOwner, doneSec);
                        pubDelivered++;
                    } else if (attempt >= maxRetries) {
                        publishOutboxMapper.markDeadLetter(
                                item.getId(), leaseOwner, PostConstants.OUTBOX_DEAD_LETTER_CODE, doneSec);
                        log.error("[outbox-publisher] 定时发布发件箱达到最大重试次数已标记死信 id={}, postId={}, attempt={}/{}",
                                item.getId(), item.getPostId(), attempt, maxRetries);
                        pubDeadLettered++;
                    } else {
                        long delay = Math.min(300L, baseBackoffSec * (1L << Math.min(attempt - 1, 6)));
                        publishOutboxMapper.markRetry(item.getId(), leaseOwner, doneSec + delay, "KAFKA_SEND_FAILED", doneSec);
                        pubRetried++;
                    }
                } catch (Exception ex) {
                    log.error("[outbox-publisher] 派发定时发布发件箱单条异常 id={}: {}", item.getId(), ex.getMessage(), ex);
                    long doneSec = Instant.now().getEpochSecond();
                    if (attempt >= maxRetries) {
                        publishOutboxMapper.markDeadLetter(
                                item.getId(), leaseOwner, PostConstants.OUTBOX_DEAD_LETTER_CODE, doneSec);
                        pubDeadLettered++;
                    } else {
                        long delay = Math.min(300L, baseBackoffSec * (1L << Math.min(attempt - 1, 6)));
                        publishOutboxMapper.markRetry(item.getId(), leaseOwner, doneSec + delay, "KAFKA_SEND_EXCEPTION", doneSec);
                        pubRetried++;
                    }
                }
            }
        }

        // 2. 派发 event_outbox（Kafka 失败补偿队列）：加 Redisson 分布式锁防多副本重发
        int[] fbCounts = dispatchFallbackOutbox(batchSize, maxRetries);
        int fbDelivered = fbCounts[0];
        int fbRetried = fbCounts[1];

        if (pubDelivered + pubRetried + pubDeadLettered + fbDelivered + fbRetried > 0) {
            log.info("[outbox-publisher] 派发完成 publishOutbox(ok={},retry={},deadLetter={}) fallbackOutbox(ok={},retry={})",
                    pubDelivered, pubRetried, pubDeadLettered, fbDelivered, fbRetried);
        }
        return new DispatchReport(pubDelivered, pubRetried, pubDeadLettered, fbDelivered, fbRetried);
    }

    private int[] dispatchFallbackOutbox(int batchSize, int maxRetries) {
        RLock lock = null;
        if (distributedLockHelper != null) {
            try {
                lock = distributedLockHelper.getLock(PostRedisKeys.FALLBACK_OUTBOX_LOCK_KEY);
                if (!lock.tryLock(0L, -1L, TimeUnit.SECONDS)) {
                    log.debug("[outbox-publisher] 补偿发件箱正由其他实例处理，本次跳过");
                    return new int[]{0, 0};
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                log.warn("[outbox-publisher] 获取补偿发件箱分布式锁被中断");
                return new int[]{0, 0};
            } catch (Exception ex) {
                log.warn("[outbox-publisher] 获取补偿发件箱分布式锁异常: {}", ex.getMessage());
                return new int[]{0, 0};
            }
        }

        int fbDelivered = 0;
        int fbRetried = 0;
        try {
            List<EventOutboxEntity> fallbackEvents = eventOutboxMapper.findPendingBatch(batchSize);
            if (fallbackEvents != null) {
                for (EventOutboxEntity item : fallbackEvents) {
                    if (item == null || item.getId() == null) {
                        continue;
                    }
                    try {
                        String topic = (item.getTopic() != null && !item.getTopic().isBlank())
                                ? item.getTopic()
                                : eventPublisher.getTopic();
                        String key = resolvePartitionKey(null, item.getPayload(), null, item.getId());
                        boolean sent = eventPublisher.sendRawSync(topic, key, item.getPayload());
                        long doneSec = Instant.now().getEpochSecond();
                        if (sent) {
                            eventOutboxMapper.markSuccess(item.getId(), doneSec);
                            fbDelivered++;
                        } else {
                            eventOutboxMapper.incrementRetryOrFail(item.getId(), maxRetries, doneSec);
                            fbRetried++;
                        }
                    } catch (Exception ex) {
                        log.error("[outbox-publisher] 派发补偿发件箱单条异常 id={}: {}", item.getId(), ex.getMessage(), ex);
                        fbRetried++;
                    }
                }
            }
        } finally {
            if (distributedLockHelper != null && lock != null) {
                distributedLockHelper.unlockSafely(lock);
            }
        }
        return new int[]{fbDelivered, fbRetried};
    }

    /**
     * 解析 Kafka 分区 Key：优先使用显式 postId，其次解析 JSON 载荷中的 post_id / postId，最后兜底回退。
     */
    public String resolvePartitionKey(Long postId, String payload, String fallbackEventKey, Long fallbackOutboxId) {
        if (postId != null && postId > 0L) {
            return String.valueOf(postId);
        }
        if (payload != null && !payload.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(payload);
                JsonNode node = root.get("post_id");
                if (node == null || node.isNull()) {
                    node = root.get("postId");
                }
                if (node != null && !node.isNull()) {
                    if (node.isIntegralNumber() && node.asLong() > 0L) {
                        return String.valueOf(node.asLong());
                    }
                    if (node.isTextual()) {
                        String text = node.asText().trim();
                        if (!text.isEmpty() && !"0".equals(text)) {
                            return text;
                        }
                    }
                }
            } catch (Exception ex) {
                log.warn("[outbox-publisher] 解析载荷 post_id 失败，回退默认分区键: {}", ex.getMessage());
            }
        }
        if (fallbackEventKey != null && !fallbackEventKey.isBlank()) {
            return fallbackEventKey;
        }
        return fallbackOutboxId != null ? String.valueOf(fallbackOutboxId) : "";
    }

    private static String buildLeaseOwner() {
        String host = "localhost";
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {
        }
        return host + "-" + ProcessHandle.current().pid() + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
