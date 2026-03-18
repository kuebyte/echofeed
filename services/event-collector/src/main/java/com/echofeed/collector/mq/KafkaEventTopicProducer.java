package com.echofeed.collector.mq;

import com.echofeed.collector.config.EventCollectorProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 基于 Spring Kafka {@link KafkaTemplate} 的批量并发异步生产者：
 * <ul>
 *     <li>单批次先全量并发提交 {@code kafkaTemplate.send(topic, message)}，充分发挥底层 {@code batch.size} 与 {@code linger.ms} 批打包吞吐；</li>
 *     <li>通过 {@link CompletableFuture#allOf(CompletableFuture[])} 配合批次级 {@code orTimeout} 统一等待确认，彻底消除循环逐条同步阻塞；</li>
 *     <li>不再在业务层叠加外层阻塞重试循环，重试与超时统一交由 Spring Kafka 生产者原生 {@code retries} 与 {@code delivery.timeout.ms} 控制。</li>
 * </ul>
 */
@Slf4j
@Component
public class KafkaEventTopicProducer implements EventTopicProducer {

    private static final long DEFAULT_SEND_TIMEOUT_MS = 5_000L;

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final long sendTimeoutMs;

    public KafkaEventTopicProducer(
            @Nullable KafkaTemplate<String, String> kafkaTemplate,
            EventCollectorProperties properties
    ) {
        this.kafkaTemplate = kafkaTemplate;
        long configuredTimeout = (properties != null && properties.getKafka() != null)
                ? properties.getKafka().getSendTimeoutMs()
                : DEFAULT_SEND_TIMEOUT_MS;
        this.sendTimeoutMs = configuredTimeout > 0L ? configuredTimeout : DEFAULT_SEND_TIMEOUT_MS;
    }

    @Override
    public BatchPublishResult produceBatch(String topic, List<String> messages) {
        if (messages == null || messages.isEmpty()) {
            return BatchPublishResult.EMPTY;
        }
        if (kafkaTemplate == null) {
            IllegalStateException err = new IllegalStateException("Kafka 生产者未配置: topic=" + topic);
            log.error("Kafka 批量投递失败: topic={}, count={}, err={}", topic, messages.size(), err.getMessage());
            return new BatchPublishResult(messages.size(), 0, messages.size(), err);
        }

        // 1. 全量异步提交至 KafkaTemplate，使底层 Producer Accumulator 能按 batch.size / linger.ms 合并发送
        List<CompletableFuture<SendResult<String, String>>> futures = new ArrayList<>(messages.size());
        int immediateFailures = 0;
        Throwable firstFailure = null;
        for (String message : messages) {
            try {
                CompletableFuture<SendResult<String, String>> future = kafkaTemplate.send(topic, message);
                if (future == null) {
                    immediateFailures++;
                    if (firstFailure == null) {
                        firstFailure = new IllegalStateException("KafkaTemplate.send 返回空 Future");
                    }
                } else {
                    futures.add(future);
                }
            } catch (Exception ex) {
                immediateFailures++;
                if (firstFailure == null) {
                    firstFailure = ex;
                }
            }
        }

        if (futures.isEmpty()) {
            log.error("Kafka 批量投递全部提交失败: topic={}, total={}, failed={}, err={}",
                    topic, messages.size(), immediateFailures,
                    firstFailure != null ? firstFailure.getMessage() : "unknown");
            return new BatchPublishResult(messages.size(), 0, immediateFailures, firstFailure);
        }

        // 2. 整批统一异步汇聚并施加批次级超时保护
        try {
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
                    .orTimeout(sendTimeoutMs, TimeUnit.MILLISECONDS)
                    .join();
        } catch (CompletionException ignored) {
            // 部分消息异常或整批超时后继续逐条核验已完成状态，精准统计成功与失败计数
        }

        // 3. 逐条汇总批次最终状态（非阻塞检查）
        int successCount = 0;
        int failureCount = immediateFailures;
        for (CompletableFuture<SendResult<String, String>> future : futures) {
            if (!future.isDone()) {
                failureCount++;
                if (firstFailure == null) {
                    firstFailure = new TimeoutException("Kafka 批量投递超时(" + sendTimeoutMs + "ms)");
                }
                continue;
            }
            if (future.isCompletedExceptionally()) {
                failureCount++;
                if (firstFailure == null) {
                    firstFailure = extractFailureCause(future);
                }
            } else {
                successCount++;
            }
        }

        if (failureCount > 0) {
            log.error("Kafka 批量投递存在失败: topic={}, total={}, success={}, failed={}, err={}",
                    topic, messages.size(), successCount, failureCount,
                    firstFailure != null ? firstFailure.getMessage() : "unknown");
        }
        return new BatchPublishResult(messages.size(), successCount, failureCount, firstFailure);
    }

    private static Throwable extractFailureCause(CompletableFuture<?> failedFuture) {
        try {
            failedFuture.join();
            return new IllegalStateException("Kafka 异步发送失败");
        } catch (CompletionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof ExecutionException execEx && execEx.getCause() != null) {
                return execEx.getCause();
            }
            return cause != null ? cause : ex;
        }
    }
}
