package com.echofeed.collector.config;

import com.echofeed.collector.dao.FrequencyRedisDao;
import com.echofeed.collector.manager.DisabledFrequencyStore;
import com.echofeed.collector.manager.FrequencyGuardManager;
import com.echofeed.collector.manager.FrequencyMonitoringStore;
import com.echofeed.collector.metrics.CollectorMetrics;
import io.github.kuebyte.base.redis.LuaScriptExecutor;
import io.github.kuebyte.base.security.context.ContextPropagatingTaskDecorator;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;

import java.time.Clock;

/**
 * event-collector 基础设施条件装配配置：
 * 常规业务 Service / Manager / Interceptor / Producer 均使用标准 Spring 组件注解自动扫描，
 * 本配置类仅保留需要条件分支或基础设施定制的 Bean（频控存储降级、Spring 托管异步执行器、兼容 text/plain 消息转换器与时钟）。
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(EventCollectorProperties.class)
public class EventCollectorConfiguration {

    /**
     * 频控异步刷盘专用 Spring 托管虚拟线程执行器 Bean 名称
     */
    public static final String FREQUENCY_TASK_EXECUTOR_BEAN = "collectorFrequencyTaskExecutor";

    /**
     * 注册系统 UTC 时钟 Bean，便于服务层与单测统一注入时间源。
     */
    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock collectorClock() {
        return Clock.systemUTC();
    }

    /**
     * 注册兼容 {@code application/json} 与 {@code sendBeacon} {@code text/plain} 的单次流反序列化转换器。
     */
    @Bean
    @ConditionalOnMissingBean(EventPayloadHttpMessageConverter.class)
    public EventPayloadHttpMessageConverter eventPayloadHttpMessageConverter(ObjectMapper objectMapper) {
        return new EventPayloadHttpMessageConverter(objectMapper);
    }

    /**
     * 注册 Spring 托管的 JDK 21 虚拟线程异步执行器：
     * 挂载 {@link ContextPropagatingTaskDecorator} 自动透传 {@code UserContext} 与 SLF4J MDC，
     * 并设置优雅停机终止等待超时，彻底替代未托管的裸虚拟线程。
     */
    @Bean(name = FREQUENCY_TASK_EXECUTOR_BEAN)
    @ConditionalOnMissingBean(name = FREQUENCY_TASK_EXECUTOR_BEAN)
    public AsyncTaskExecutor collectorFrequencyTaskExecutor(
            ObjectProvider<ContextPropagatingTaskDecorator> taskDecoratorProvider
    ) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("collector-freq-");
        executor.setVirtualThreads(true);
        executor.setTaskTerminationTimeout(15_000L);
        ContextPropagatingTaskDecorator decorator = taskDecoratorProvider.getIfAvailable(ContextPropagatingTaskDecorator::new);
        executor.setTaskDecorator(decorator);
        return executor;
    }

    /**
     * 条件装配分钟级频控存储：
     * 启用且具备 {@link RedissonClient} 时装配 {@link FrequencyGuardManager}（外置 Lua + RBatch Pipeline + 停机 drain 刷盘），
     * 否则平滑降级为 {@link DisabledFrequencyStore}。
     */
    @Bean
    @ConditionalOnMissingBean(FrequencyMonitoringStore.class)
    public FrequencyMonitoringStore frequencyMonitoringStore(
            ObjectProvider<RedissonClient> redissonClientProvider,
            ObjectProvider<LuaScriptExecutor> luaScriptExecutorProvider,
            EventCollectorProperties properties,
            DynamicCollectorConfigService dynamicConfigService,
            CollectorMetrics metrics,
            @Qualifier(FREQUENCY_TASK_EXECUTOR_BEAN) AsyncTaskExecutor frequencyTaskExecutor
    ) {
        EventCollectorProperties.MarkingFrequency freqProps = properties.getMarkingFrequency();
        RedissonClient redissonClient = redissonClientProvider.getIfAvailable();
        if (!freqProps.isEnabled() || freqProps.getQueueCapacity() <= 0 || redissonClient == null) {
            log.warn("分钟级频控存储已降级关闭: enabled={}, queueCapacity={}, redissonReady={}",
                    freqProps.isEnabled(), freqProps.getQueueCapacity(), redissonClient != null);
            return new DisabledFrequencyStore(freqProps.effectiveUidKeyPrefix(), freqProps.effectiveDeviceKeyPrefix());
        }
        LuaScriptExecutor luaScriptExecutor = luaScriptExecutorProvider.getIfAvailable(
                () -> new LuaScriptExecutor(redissonClient)
        );
        FrequencyRedisDao redisDao = new FrequencyRedisDao(redissonClient, luaScriptExecutor);
        return new FrequencyGuardManager(redisDao, properties, dynamicConfigService, metrics, frequencyTaskExecutor);
    }
}
