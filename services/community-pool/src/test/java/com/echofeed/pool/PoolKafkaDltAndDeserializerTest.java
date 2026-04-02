package com.echofeed.pool;

import com.echofeed.pool.config.PoolKafkaConfiguration;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.PostEventConsumer;
import com.echofeed.pool.mq.ReportEventConsumer;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import com.echofeed.pool.mq.dto.TrackEvent;
import com.echofeed.pool.service.PostEventProcessor;
import com.echofeed.pool.service.ReportEventProcessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.SerializationUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证 Kafka DLT 错误处理器（{@link DefaultErrorHandler} + {@link DeadLetterPublishingRecoverer} + 指数退避最大 5 次）、
 * 强类型 {@code ErrorHandlingDeserializer} + {@code JsonDeserializer} 及消费者毒丸旁路直发 {@code *.DLT} 能力。
 */
@ExtendWith(MockitoExtension.class)
class PoolKafkaDltAndDeserializerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private PostEventProcessor postEventProcessor;
    @Mock
    private ReportEventProcessor reportEventProcessor;
    @Mock
    private Acknowledgment acknowledgment;

    @Test
    @SuppressWarnings("unchecked")
    void errorHandlerShouldRouteNonRetryableExceptionsDirectlyToDltWithZeroRetries() {
        KafkaOperations<Object, Object> kafkaOps = mock(KafkaOperations.class);
        when(kafkaOps.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));

        DeadLetterPublishingRecoverer recoverer = PoolKafkaConfiguration.createDeadLetterPublishingRecoverer(kafkaOps);
        DefaultErrorHandler errorHandler = PoolKafkaConfiguration.createErrorHandler(recoverer, 100L);

        ConsumerRecord<Object, Object> poisonRecord = new ConsumerRecord<>(
                "community.post.events", 2, 42L, "post-1", "bad-payload");
        Consumer<?, ?> consumer = mock(Consumer.class);
        when(consumer.partitionsFor(eq("community.post.events.DLT"), any())).thenReturn(List.of(
                new PartitionInfo("community.post.events.DLT", 0, null, null, null),
                new PartitionInfo("community.post.events.DLT", 1, null, null, null),
                new PartitionInfo("community.post.events.DLT", 2, null, null, null)
        ));
        when(consumer.partitionsFor(eq("community.track.events.DLT"), any())).thenReturn(List.of(
                new PartitionInfo("community.track.events.DLT", 0, null, null, null),
                new PartitionInfo("community.track.events.DLT", 1, null, null, null)
        ));
        MessageListenerContainer container = mock(MessageListenerContainer.class);

        // IllegalArgumentException 已注册为不可重试异常，应立即投递 community.post.events.DLT（同分区 2）
        errorHandler.handleOne(new IllegalArgumentException("invalid event"), poisonRecord, consumer, container);

        ArgumentCaptor<ProducerRecord<Object, Object>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaOps).send(captor.capture());
        ProducerRecord<Object, Object> dltRecord = captor.getValue();
        assertThat(dltRecord.topic()).isEqualTo("community.post.events.DLT");
        assertThat(dltRecord.partition()).isEqualTo(2);
        assertThat(dltRecord.key()).isEqualTo("post-1");

        // DeserializationException 也必须直发 DLT，不触发无限重试
        ConsumerRecord<Object, Object> deserRecord = new ConsumerRecord<>(
                "community.track.events", 1, 99L, "k", null);
        DeserializationException deserEx = new DeserializationException(
                "broken json", "{broken".getBytes(StandardCharsets.UTF_8), false, null);
        errorHandler.handleOne(deserEx, deserRecord, consumer, container);

        verify(kafkaOps, org.mockito.Mockito.times(2)).send(captor.capture());
        ProducerRecord<Object, Object> trackDlt = captor.getValue();
        assertThat(trackDlt.topic()).isEqualTo("community.track.events.DLT");
        assertThat(trackDlt.partition()).isEqualTo(1);
    }

    @Test
    void typedValueDeserializerShouldDeserializeValidDtoAndCapturePoisonPillHeaderWithoutThrowing() {
        try (Deserializer<PostChangeEvent> postDeserializer =
                     PoolKafkaConfiguration.createTypedValueDeserializer(PostChangeEvent.class, objectMapper);
             Deserializer<TrackEvent> trackDeserializer =
                     PoolKafkaConfiguration.createTypedValueDeserializer(TrackEvent.class, objectMapper)) {

            // 1. 合法帖子事件应直接反序列化为强类型 PostChangeEvent（支持字符串 post_id 与宽松布尔 is_pinned）
            RecordHeaders okHeaders = new RecordHeaders();
            byte[] validPostBytes = """
                    {"event_type":"publish","post_id":"9007199254740993","is_pinned":"1","target_audience":[1,2]}
                    """.getBytes(StandardCharsets.UTF_8);
            PostChangeEvent parsedPost = postDeserializer.deserialize("community.post.events", okHeaders, validPostBytes);
            assertThat(parsedPost).isNotNull();
            assertThat(parsedPost.getEventType()).isEqualTo("publish");
            assertThat(parsedPost.getPostId()).isEqualTo(9007199254740993L);
            assertThat(parsedPost.isPinnedValue()).isTrue();

            // 2. 畸形 JSON 毒丸应由 ErrorHandlingDeserializer 静默返回 null 并写入异常头，不阻塞 poll()
            RecordHeaders badHeaders = new RecordHeaders();
            PostChangeEvent poisonPost = postDeserializer.deserialize(
                    "community.post.events", badHeaders, "{not-valid-json".getBytes(StandardCharsets.UTF_8));
            assertThat(poisonPost).isNull();
            assertThat(badHeaders.lastHeader(SerializationUtils.VALUE_DESERIALIZER_EXCEPTION_HEADER)).isNotNull();

            // 3. 合法埋点事件直接反序列化为强类型 TrackEvent
            RecordHeaders trackHeaders = new RecordHeaders();
            byte[] validTrackBytes = """
                    {"event":"community_post_click","scene":"discover","user_id":"888","properties":{"post_id":"101"}}
                    """.getBytes(StandardCharsets.UTF_8);
            TrackEvent parsedTrack = trackDeserializer.deserialize("community.track.events", trackHeaders, validTrackBytes);
            assertThat(parsedTrack).isNotNull();
            assertThat(parsedTrack.resolveUserId()).isEqualTo(888L);
            assertThat(parsedTrack.resolvePostId()).isEqualTo(101L);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void consumersShouldBypassPoisonPillToDltWhileProcessingHealthyRecordsInSameBatch() {
        DeadLetterPublishingRecoverer recoverer = mock(DeadLetterPublishingRecoverer.class);
        PoolMetrics metrics = new PoolMetrics(new SimpleMeterRegistry());

        PostEventConsumer postConsumer = new PostEventConsumer(postEventProcessor, metrics, recoverer);
        PostChangeEvent goodEvent = new PostChangeEvent();
        goodEvent.setEventType("publish");
        goodEvent.setPostId(1001L);

        ConsumerRecord<String, PostChangeEvent> goodRec = new ConsumerRecord<>("community.post.events", 0, 1L, "1001", goodEvent);
        ConsumerRecord<String, PostChangeEvent> poisonRec = new ConsumerRecord<>("community.post.events", 0, 2L, "bad", null);

        postConsumer.onPostEvents(List.of(goodRec, poisonRec), acknowledgment);

        verify(recoverer).accept(org.mockito.ArgumentMatchers.eq(poisonRec), any(IllegalArgumentException.class));
        verify(postEventProcessor).processEvents(List.of(goodEvent));
        verify(acknowledgment).acknowledge();

        // 埋点消费者同样应旁路毒丸记录并正常处理同批合法埋点
        DeadLetterPublishingRecoverer trackRecoverer = mock(DeadLetterPublishingRecoverer.class);
        Acknowledgment trackAck = mock(Acknowledgment.class);
        ReportEventConsumer reportConsumer = new ReportEventConsumer(reportEventProcessor, metrics, trackRecoverer);
        ConsumerRecord<String, TrackEvent> poisonTrack = new ConsumerRecord<>("community.track.events", 0, 5L, "k", null);

        reportConsumer.onTrackEvents(List.of(poisonTrack), trackAck);
        verify(trackRecoverer).accept(org.mockito.ArgumentMatchers.eq(poisonTrack), any(IllegalArgumentException.class));
        verify(reportEventProcessor, never()).processEvents(any());
        verify(trackAck).acknowledge();
    }

    @Test
    void dltValueSerializerShouldHandleRawBytesStringsAndTypedDtos() {
        try (Serializer<Object> serializer = PoolKafkaConfiguration.createDltValueSerializer(objectMapper)) {
            byte[] raw = "{bad".getBytes(StandardCharsets.UTF_8);
            assertThat(serializer.serialize("community.post.events.DLT", raw)).isEqualTo(raw);

            byte[] strBytes = serializer.serialize("community.post.events.DLT", "plain-text");
            assertThat(new String(strBytes, StandardCharsets.UTF_8)).isEqualTo("plain-text");

            PostChangeEvent dto = new PostChangeEvent();
            dto.setEventType("delete");
            dto.setPostId(777L);
            byte[] jsonBytes = serializer.serialize("community.post.events.DLT", dto);
            String json = new String(jsonBytes, StandardCharsets.UTF_8);
            assertThat(json).contains("\"event_type\":\"delete\"").contains("777");
        }
    }
}
