package com.echofeed.post.mq;

import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.entity.EventOutboxEntity;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.enums.OutboxStatus;
import com.echofeed.post.mapper.EventOutboxMapper;
import com.echofeed.post.service.PostDomainRules;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 帖子生命周期 Kafka 事件发布器（投递至 {@code community.post.events}，失败自动落库 {@code event_outbox} 补偿）。
 */
@Slf4j
@Component
public class PostEventPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final EventOutboxMapper eventOutboxMapper;
    private final CommunityPostProperties properties;
    private final ObjectMapper objectMapper;

    @Autowired
    public PostEventPublisher(
            ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider,
            EventOutboxMapper eventOutboxMapper,
            CommunityPostProperties properties,
            ObjectMapper objectMapper
    ) {
        this(
                kafkaTemplateProvider != null ? kafkaTemplateProvider.getIfAvailable() : null,
                eventOutboxMapper,
                properties,
                objectMapper
        );
    }

    /**
     * 供单元测试直接构造。
     */
    public PostEventPublisher(
            KafkaTemplate<String, String> kafkaTemplate,
            EventOutboxMapper eventOutboxMapper,
            CommunityPostProperties properties,
            ObjectMapper objectMapper
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.eventOutboxMapper = eventOutboxMapper;
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.objectMapper = objectMapper;
    }

    public String getTopic() {
        String topic = properties.getKafka().getPostEventsTopic();
        return (topic != null && !topic.isBlank()) ? topic.trim() : "community.post.events";
    }

    /**
     * 构造标准帖子变更事件对象。
     */
    public PostChangeEvent buildEvent(
            String eventType,
            PostEntity post,
            List<Integer> oldTargetAudience,
            long operatorId,
            String requestId,
            Long taskId,
            Integer generation
    ) {
        long now = Instant.now().getEpochSecond();
        PostChangeEvent evt = new PostChangeEvent();
        evt.setEventId(UUID.randomUUID().toString());
        evt.setEventType(eventType);
        evt.setPostId(post.getId() != null ? post.getId() : 0L);
        evt.setTimestamp(now);
        evt.setStatus(post.getStatus() != null ? post.getStatus() : 0);
        evt.setTargetAudience(PostDomainRules.normalizeTargetAudience(post.getTargetAudience()));
        evt.setOldTargetAudience(oldTargetAudience);
        evt.setPinned(Boolean.TRUE.equals(post.getIsPinned()));
        evt.setPinExpireAt(post.getPinnedExpireAt() != null ? post.getPinnedExpireAt() : 0L);
        evt.setRealLikeCount(post.getRealLikeCount() != null ? post.getRealLikeCount() : 0);
        evt.setPublishedAt(post.getPublishedAt() != null ? post.getPublishedAt() : 0L);
        evt.setTaskId(taskId);
        evt.setGeneration(generation);
        evt.setOperatorId(operatorId);
        evt.setRequestId(requestId);
        return evt;
    }

    public String serializeEvent(PostChangeEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception ex) {
            throw new IllegalStateException("序列化帖子事件 JSON 失败", ex);
        }
    }

    /**
     * 发送事件到 Kafka；若 Kafka 暂不可用或超时，自动写入 {@code event_outbox} 交由后台任务补发。
     */
    public void publishWithOutboxFallback(PostChangeEvent event) {
        if (event == null) {
            return;
        }
        String topic = getTopic();
        String payload = serializeEvent(event);
        String key = Long.toString(event.getPostId());
        if (sendRawSync(topic, key, payload)) {
            return;
        }
        try {
            long now = Instant.now().getEpochSecond();
            EventOutboxEntity entity = new EventOutboxEntity();
            entity.setTopic(topic);
            entity.setPayload(payload);
            entity.setStatus((short) OutboxStatus.PENDING.getCode());
            entity.setRetryCount(0);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            eventOutboxMapper.insert(entity);
            log.warn("Kafka 发送失败，已写入 event_outbox 补偿 postId={}, eventType={}",
                    event.getPostId(), event.getEventType());
        } catch (Exception ex) {
            log.error("写入 event_outbox 补偿失败 postId={}, eventType={}: {}",
                    event.getPostId(), event.getEventType(), ex.getMessage());
        }
    }

    /**
     * 直接同步投递原始 JSON 事件到 Kafka，返回是否投递成功（供 Outbox 补发服务调用）。
     */
    public boolean sendRawSync(String topic, String key, String payload) {
        if (kafkaTemplate == null) {
            log.debug("KafkaTemplate 未配置，跳过直接发送 topic={}", topic);
            return false;
        }
        try {
            kafkaTemplate.send(topic, key, payload).get(3L, TimeUnit.SECONDS);
            return true;
        } catch (Exception ex) {
            log.warn("Kafka 同步投递失败 topic={}, key={}: {}", topic, key, ex.getMessage());
            return false;
        }
    }
}
