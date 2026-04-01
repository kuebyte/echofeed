package com.echofeed.pool.mq;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.config.PoolKafkaConfiguration;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import com.echofeed.pool.service.PostEventProcessor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code community.post.events} 帖子生命周期变更事件 Kafka 批量消费者（强类型 {@link PostChangeEvent}）。
 * <p>
 * 仅在 {@code all} 或 {@code event-consumer} Profile 下装配启用；
 * 遇反序列化毒丸记录时立即旁路投递至 {@code *.DLT} 死信 Topic，避免阻断同批次合法事件处理。
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
public class PostEventConsumer {

    private final PostEventProcessor processor;
    private final PoolMetrics metrics;
    private final DeadLetterPublishingRecoverer dltRecoverer;

    @Autowired
    public PostEventConsumer(
            PostEventProcessor processor,
            PoolMetrics metrics,
            @Qualifier(PoolKafkaConfiguration.DLT_RECOVERER)
            ObjectProvider<DeadLetterPublishingRecoverer> dltRecovererProvider
    ) {
        this(processor, metrics, dltRecovererProvider != null ? dltRecovererProvider.getIfAvailable() : null);
    }

    public PostEventConsumer(
            PostEventProcessor processor,
            PoolMetrics metrics,
            DeadLetterPublishingRecoverer dltRecoverer
    ) {
        this.processor = processor;
        this.metrics = metrics;
        this.dltRecoverer = dltRecoverer;
    }

    @KafkaListener(
            id = "pool-post-event-consumer",
            topics = "#{@poolKafkaBinding.postEventTopics()}",
            groupId = "#{@poolKafkaBinding.postEventGroupId()}",
            containerFactory = "postEventKafkaListenerContainerFactory"
    )
    public void onPostEvents(List<ConsumerRecord<String, PostChangeEvent>> records, Acknowledgment acknowledgment) {
        if (records == null || records.isEmpty()) {
            acknowledgment.acknowledge();
            return;
        }
        List<PostChangeEvent> validEvents = new ArrayList<>(records.size());
        for (ConsumerRecord<String, PostChangeEvent> record : records) {
            if (record == null) {
                continue;
            }
            if (record.value() == null) {
                handleDeserializationPoisonPill(record);
                continue;
            }
            validEvents.add(record.value());
        }
        if (!validEvents.isEmpty()) {
            processor.processEvents(validEvents);
        }
        acknowledgment.acknowledge();
    }

    private void handleDeserializationPoisonPill(ConsumerRecord<String, PostChangeEvent> record) {
        if (metrics != null) {
            metrics.recordPostEventDrop("parse_error", "unknown");
        }
        log.warn("[pool-event] 检测到反序列化失败毒丸消息，直发死信队列: topic={}, partition={}, offset={}",
                record.topic(), record.partition(), record.offset());
        if (dltRecoverer != null) {
            dltRecoverer.accept(record, new IllegalArgumentException("post event deserialization failed"));
        }
    }
}
