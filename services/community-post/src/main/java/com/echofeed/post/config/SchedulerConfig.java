package com.echofeed.post.config;

import io.github.kuebyte.base.security.context.ContextPropagatingTaskDecorator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 定时任务调度线程池配置：避免 Spring 默认单线程调度导致 Outbox、定时发帖、Feed 重建与积分批处理互相阻塞，
 * 并挂载 {@link ContextPropagatingTaskDecorator} 透传 MDC 与用户上下文。
 */
@Configuration
public class SchedulerConfig {

    /**
     * 注册社区帖子服务专用多线程 {@link TaskScheduler}（核心线程数 >= 4，支持停机优雅等待）。
     */
    @Bean
    public TaskScheduler taskScheduler(ObjectProvider<ContextPropagatingTaskDecorator> decoratorProvider) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(6);
        scheduler.setThreadNamePrefix("post-sched-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(30);
        ContextPropagatingTaskDecorator decorator = decoratorProvider.getIfAvailable(ContextPropagatingTaskDecorator::new);
        scheduler.setTaskDecorator(decorator);
        scheduler.initialize();
        return scheduler;
    }
}
