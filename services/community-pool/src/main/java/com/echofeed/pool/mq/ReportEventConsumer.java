package com.echofeed.pool.mq;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.config.PoolKafkaConfiguration;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.TrackEvent;
import com.echofeed.pool.service.ReportEventProcessor;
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
 * {@code community.track.events} 社区行为埋点 Kafka 批量消费者（强类型 {@link TrackEvent}）。
 * <p>
 * 仅在 {@code all} 或 {@code report-consumer} Profile 下装配启用；
 * 遇反序列化毒丸记录时立即旁路投递至 {@code *.DLT} 死信 Topic，保障同批次正常埋点不受阻塞。
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.REPORT_CONSUMER)
public class ReportEventConsumer {

    private final ReportEventProcessor processor;
    private final PoolMetrics metrics;
    private final DeadLetterPublishingRecoverer dltRecoverer;

    @Autowired
    public ReportEventConsumer(
            ReportEventProcessor processor,
            PoolMetrics metrics,
            @Qualifier(PoolKafkaConfiguration.DLT_RECOVERER)
            ObjectProvider<DeadLetterPublishingRecoverer> dltRecovererProvider
    ) {
        this(processor, metrics, dltRecovererProvider != null ? dltRecovererProvider.getIfAvailable() : null);
    }

    public ReportEventConsumer(
            ReportEventProcessor processor,
            PoolMetrics metrics,
            DeadLetterPublishingRecoverer dltRecoverer
    ) {
        this.processor = processor;
        this.metrics = metrics;
        this.dltRecoverer = dltRecoverer;
    }

    @KafkaListener(
            id = "pool-report-event-consumer",
            topics = "#{@poolKafkaBinding.reportEventTopics()}",
            groupId = "#{@poolKafkaBinding.reportEventGroupId()}",
            containerFactory = "reportEventKafkaListenerContainerFactory"
    )
    public void onTrackEvents(List<ConsumerRecord<String, TrackEvent>> records, Acknowledgment acknowledgment) {
        if (records == null || records.isEmpty()) {
            acknowledgment.acknowledge();
            return;
        }
        List<TrackEvent> validEvents = new ArrayList<>(records.size());
        for (ConsumerRecord<String, TrackEvent> record : records) {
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

    private void handleDeserializationPoisonPill(ConsumerRecord<String, TrackEvent> record) {
        if (metrics != null) {
            metrics.recordReportDrop("parse_error", "unknown");
        }
        log.warn("[pool-report] 检测到反序列化失败毒丸埋点，直发死信队列: topic={}, partition={}, offset={}",
                record.topic(), record.partition(), record.offset());
        if (dltRecoverer != null) {
            dltRecoverer.accept(record, new IllegalArgumentException("track event deserialization failed"));
        }
    }
}
