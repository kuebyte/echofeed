package com.echofeed.pool.config;

import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import com.echofeed.pool.mq.dto.TrackEvent;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.messaging.converter.MessageConversionException;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 双 Kafka 消费者容器工厂与死信队列（{@code *.DLT}）错误治理配置：
 * <ul>
 *     <li>仅在 {@code all} / {@code event-consumer} / {@code report-consumer} Profile 下启用 {@code @EnableKafka}，
 *     {@code api} Profile 下零 Kafka 消费者连接；</li>
 *     <li>全面采用 {@link ErrorHandlingDeserializer} + 类型化 {@link JsonDeserializer}（彻底告别裸字符串/裸 Map）；</li>
 *     <li>统一装配 {@link DefaultErrorHandler} + {@link DeadLetterPublishingRecoverer}（投递 {@code *.DLT}）+
 *     {@link ExponentialBackOffWithMaxRetries}（最多 5 次指数退避），并将反序列化与参数非法异常设为不可重试直发死信，
 *     彻底消除毒丸消息无限重试阻塞分区风险。</li>
 * </ul>
 */
@Configuration
@EnableKafka
@ConditionalOnPoolRole({PoolRole.EVENT_CONSUMER, PoolRole.REPORT_CONSUMER})
public class PoolKafkaConfiguration {

    public static final int DEFAULT_MAX_RETRIES = 5;
    public static final String DLT_SUFFIX = ".DLT";
    public static final String DLT_KAFKA_TEMPLATE = "poolDltKafkaTemplate";
    public static final String DLT_RECOVERER = "poolDeadLetterPublishingRecoverer";

    /**
     * 创建供死信投递使用的通用 {@link KafkaTemplate}，支持自动序列化毒丸原始 {@code byte[]}、字符串与强类型事件 DTO。
     */
    @Bean(name = DLT_KAFKA_TEMPLATE)
    public KafkaTemplate<Object, Object> poolDltKafkaTemplate(
            KafkaProperties kafkaProperties,
            ObjectProvider<SslBundles> sslBundlesProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        ObjectMapper mapper = resolveObjectMapper(objectMapperProvider);
        Map<String, Object> producerProps = new HashMap<>(kafkaProperties.buildProducerProperties(sslBundlesProvider.getIfAvailable()));
        Serializer<Object> valueSerializer = createDltValueSerializer(mapper);
        ProducerFactory<Object, Object> producerFactory = new DefaultKafkaProducerFactory<>(
                producerProps,
                new StringOrObjectKeySerializer(),
                valueSerializer
        );
        return new KafkaTemplate<>(producerFactory);
    }

    /**
     * 死信发布恢复器：统一路由至 {@code <sourceTopic>.DLT} 同分区，防止毒丸消息或耗尽重试消息阻塞消费位点。
     */
    @Bean(name = DLT_RECOVERER)
    public DeadLetterPublishingRecoverer poolDeadLetterPublishingRecoverer(
            @Qualifier(DLT_KAFKA_TEMPLATE) KafkaOperations<Object, Object> dltKafkaTemplate
    ) {
        return createDeadLetterPublishingRecoverer(dltKafkaTemplate);
    }

    @Bean(name = "postEventKafkaListenerContainerFactory")
    @ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
    public ConcurrentKafkaListenerContainerFactory<String, PostChangeEvent> postEventKafkaListenerContainerFactory(
            KafkaProperties kafkaProperties,
            PoolProperties poolProperties,
            ObjectProvider<SslBundles> sslBundlesProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            @Qualifier(DLT_RECOVERER) DeadLetterPublishingRecoverer dltRecoverer
    ) {
        PoolProperties.ConsumerSpec spec = poolProperties.getKafka().getPostEventConsumer();
        ObjectMapper mapper = resolveObjectMapper(objectMapperProvider);
        return buildTypedBatchFactory(
                kafkaProperties,
                spec,
                sslBundlesProvider.getIfAvailable(),
                PostChangeEvent.class,
                mapper,
                dltRecoverer
        );
    }

    @Bean(name = "reportEventKafkaListenerContainerFactory")
    @ConditionalOnPoolRole(PoolRole.REPORT_CONSUMER)
    public ConcurrentKafkaListenerContainerFactory<String, TrackEvent> reportEventKafkaListenerContainerFactory(
            KafkaProperties kafkaProperties,
            PoolProperties poolProperties,
            ObjectProvider<SslBundles> sslBundlesProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            @Qualifier(DLT_RECOVERER) DeadLetterPublishingRecoverer dltRecoverer
    ) {
        PoolProperties.ConsumerSpec spec = poolProperties.getKafka().getReportEventConsumer();
        ObjectMapper mapper = resolveObjectMapper(objectMapperProvider);
        return buildTypedBatchFactory(
                kafkaProperties,
                spec,
                sslBundlesProvider.getIfAvailable(),
                TrackEvent.class,
                mapper,
                dltRecoverer
        );
    }

    /**
     * 构造路由至 {@code <topic>.DLT} 的死信恢复器（暴露给配置与单测共用）。
     */
    public static DeadLetterPublishingRecoverer createDeadLetterPublishingRecoverer(
            KafkaOperations<?, ?> kafkaOperations
    ) {
        return new DeadLetterPublishingRecoverer(
                kafkaOperations,
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, record.partition())
        );
    }

    /**
     * 构造带指数退避（最多 5 次）与不可重试异常白名单的 {@link DefaultErrorHandler}（供配置与单测共用）。
     */
    public static DefaultErrorHandler createErrorHandler(
            DeadLetterPublishingRecoverer recoverer,
            long initialRetryIntervalMs
    ) {
        long safeInitial = Math.max(100L, initialRetryIntervalMs);
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(DEFAULT_MAX_RETRIES);
        backOff.setInitialInterval(safeInitial);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(Math.max(1000L, safeInitial * 16L));

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        errorHandler.addNotRetryableExceptions(
                DeserializationException.class,
                MessageConversionException.class,
                IllegalArgumentException.class
        );
        return errorHandler;
    }

    /**
     * 构造包裹 {@link ErrorHandlingDeserializer} 的强类型 JSON 反序列化器（避免单条坏消息在 poll 阶段无限抛异常）。
     */
    public static <T> Deserializer<T> createTypedValueDeserializer(Class<T> targetType, ObjectMapper objectMapper) {
        JsonDeserializer<T> jsonDeserializer = new JsonDeserializer<>(targetType, objectMapper, false);
        jsonDeserializer.addTrustedPackages("com.echofeed.pool.mq.dto");
        jsonDeserializer.setRemoveTypeHeaders(false);
        return new ErrorHandlingDeserializer<>(jsonDeserializer);
    }

    /**
     * 构造死信多类型序列化器：原始 {@code byte[]} 原样透传，字符串按 UTF-8，其余 DTO 走 JSON 序列化。
     */
    public static Serializer<Object> createDltValueSerializer(ObjectMapper objectMapper) {
        Map<Class<?>, Serializer<?>> delegates = new LinkedHashMap<>();
        delegates.put(byte[].class, new ByteArraySerializer());
        delegates.put(String.class, new StringSerializer());
        delegates.put(Object.class, new JsonSerializer<>(objectMapper));
        return new DelegatingByTypeSerializer(delegates, true);
    }

    private <T> ConcurrentKafkaListenerContainerFactory<String, T> buildTypedBatchFactory(
            KafkaProperties kafkaProperties,
            PoolProperties.ConsumerSpec spec,
            SslBundles sslBundles,
            Class<T> payloadType,
            ObjectMapper objectMapper,
            DeadLetterPublishingRecoverer dltRecoverer
    ) {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildConsumerProperties(sslBundles));
        if (spec.getGroupId() != null && !spec.getGroupId().isBlank()) {
            props.put(ConsumerConfig.GROUP_ID_CONFIG, spec.getGroupId().trim());
        }
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        if (spec.getAutoOffsetReset() != null && !spec.getAutoOffsetReset().isBlank()) {
            props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, spec.getAutoOffsetReset().trim());
        }
        if (spec.getBatchSize() > 0) {
            props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, spec.getBatchSize());
        }
        if (spec.getBatchTimeMs() > 0) {
            props.put(ConsumerConfig.FETCH_MAX_WAIT_MS_CONFIG, spec.getBatchTimeMs());
        }
        if (spec.getSessionTimeoutMs() > 0) {
            props.put(ConsumerConfig.SESSION_TIMEOUT_MS_CONFIG, spec.getSessionTimeoutMs());
        }
        // 移除可能从全局属性继承的字符类反序列化器键，统一由显式实例化的 ErrorHandlingDeserializer 接管
        props.remove(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG);
        props.remove(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG);

        Deserializer<String> keyDeserializer = new ErrorHandlingDeserializer<>(new StringDeserializer());
        Deserializer<T> valueDeserializer = createTypedValueDeserializer(payloadType, objectMapper);
        ConsumerFactory<String, T> consumerFactory = new DefaultKafkaConsumerFactory<>(
                props,
                keyDeserializer,
                valueDeserializer
        );

        ConcurrentKafkaListenerContainerFactory<String, T> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setBatchListener(true);
        factory.setConcurrency(Math.max(1, spec.getConcurrency()));
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        factory.setCommonErrorHandler(createErrorHandler(dltRecoverer, spec.getRetryIntervalMs()));
        return factory;
    }

    private static ObjectMapper resolveObjectMapper(ObjectProvider<ObjectMapper> provider) {
        ObjectMapper mapper = provider != null ? provider.getIfAvailable() : null;
        if (mapper != null) {
            return mapper;
        }
        ObjectMapper fallback = new ObjectMapper();
        fallback.registerModule(new JavaTimeModule());
        fallback.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        fallback.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        return fallback;
    }

    /**
     * 兼容死信 Key 为 {@code String}、{@code byte[]} 或任意对象的轻量序列化器。
     */
    private static final class StringOrObjectKeySerializer implements Serializer<Object> {
        private final StringSerializer stringSerializer = new StringSerializer();

        @Override
        public byte[] serialize(String topic, Object data) {
            if (data == null) {
                return null;
            }
            if (data instanceof byte[] bytes) {
                return bytes;
            }
            return stringSerializer.serialize(topic, String.valueOf(data));
        }
    }
}
