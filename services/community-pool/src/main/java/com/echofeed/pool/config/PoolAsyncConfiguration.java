package com.echofeed.pool.config;

import io.github.kuebyte.base.security.context.ContextPropagatingTaskDecorator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;

/**
 * 内容池 Spring 托管虚拟线程异步执行器配置：
 * 统一挂载 {@link ContextPropagatingTaskDecorator} 透传用户上下文与 SLF4J MDC，
 * 并设置优雅停机等待超时，彻底替代未托管虚拟线程池。
 */
@Configuration
public class PoolAsyncConfiguration {

    public static final String POOL_VIRTUAL_TASK_EXECUTOR = "poolVirtualTaskExecutor";

    @Bean(name = POOL_VIRTUAL_TASK_EXECUTOR)
    public AsyncTaskExecutor poolVirtualTaskExecutor(
            ObjectProvider<ContextPropagatingTaskDecorator> taskDecoratorProvider
    ) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("pool-vt-");
        executor.setVirtualThreads(true);
        ContextPropagatingTaskDecorator decorator = taskDecoratorProvider.getIfAvailable(ContextPropagatingTaskDecorator::new);
        executor.setTaskDecorator(decorator);
        executor.setTaskTerminationTimeout(15_000L);
        return executor;
    }
}
