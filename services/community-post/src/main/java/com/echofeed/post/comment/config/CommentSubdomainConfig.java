package com.echofeed.post.comment.config;

import io.github.kuebyte.base.security.context.ContextPropagatingTaskDecorator;
import com.echofeed.post.comment.interceptor.CommentAuthInterceptor;
import com.echofeed.post.comment.interceptor.CommentRequestBodyLimitFilter;
import com.echofeed.post.comment.interceptor.CommentStrictJsonMessageConverter;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * 评论子域 Spring Web MVC、请求体上限过滤器与 Spring 托管虚拟线程执行器配置：
 * <ul>
 *     <li>将 {@link CommentAuthInterceptor} 注册在 {@code order = 100}（位于 R6a {@code PostAuthInterceptor} 之后）；</li>
 *     <li>在消息转换器链首位插入仅作用于 {@code StrictCommentReqDTO} 的严格 JSON 转换器；</li>
 *     <li>通过 {@link SimpleAsyncTaskExecutor}（开启 JDK 21 虚拟线程 + {@link ContextPropagatingTaskDecorator}）
 *         托管审核与资料拉取并发任务，零未托管虚拟线程池。</li>
 * </ul>
 */
@Configuration
@RequiredArgsConstructor
public class CommentSubdomainConfig implements WebMvcConfigurer {

    private static final String[] COMMENT_INTERCEPTOR_PATTERNS = {
            "/internal/v1/community/comments",
            "/internal/v1/community/comments/**",
            "/internal/v1/community/interaction-reminders",
            "/internal/v1/community/interaction-reminders/**",
            "/api/admin/v1/community/posts/comment-pin",
            "/api/admin/v1/community/posts/comments",
            "/api/admin/v1/community/posts/comment-setting/update",
            "/api/admin/v1/community/comments/**",
            "/api/admin/v1/community/featured-comments/**"
    };

    private static final String[] COMMENT_FILTER_PATTERNS = {
            "/internal/v1/community/comments",
            "/internal/v1/community/comments/*",
            "/internal/v1/community/interaction-reminders",
            "/internal/v1/community/interaction-reminders/*",
            "/api/admin/v1/community/posts/comment-pin",
            "/api/admin/v1/community/posts/comments",
            "/api/admin/v1/community/posts/comment-setting/update",
            "/api/admin/v1/community/comments/*",
            "/api/admin/v1/community/comments/*/*",
            "/api/admin/v1/community/featured-comments/*",
            "/api/admin/v1/community/featured-comments/*/*"
    };

    private final CommentAuthInterceptor commentAuthInterceptor;
    private final CommentSettingsManager settingsManager;
    private final ObjectMapper objectMapper;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(commentAuthInterceptor)
                .addPathPatterns(COMMENT_INTERCEPTOR_PATTERNS)
                .order(100);
    }

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        converters.addFirst(new CommentStrictJsonMessageConverter(objectMapper, settingsManager));
    }

    /**
     * 评论子域 Spring 托管虚拟线程执行器（静态注册避免与 {@link CommentAuthInterceptor} 形成构造循环依赖，
     * 自动透传 MDC 与用户上下文，优雅停机等待 15 秒）。
     */
    @Bean("commentVirtualTaskExecutor")
    public static AsyncTaskExecutor commentVirtualTaskExecutor() {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("comment-vt-");
        executor.setVirtualThreads(true);
        executor.setTaskDecorator(new ContextPropagatingTaskDecorator());
        executor.setTaskTerminationTimeout(15_000L);
        return executor;
    }

    /**
     * 注册评论路由专属请求体流式大小保护过滤器（静态注册并按参数注入配置管理器，避免 Tomcat 阶段提前拉起 MVC 拦截器链）。
     */
    @Bean
    public static FilterRegistrationBean<CommentRequestBodyLimitFilter> commentRequestBodyLimitFilterRegistration(
            CommentSettingsManager settingsManager
    ) {
        FilterRegistrationBean<CommentRequestBodyLimitFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new CommentRequestBodyLimitFilter(settingsManager));
        bean.addUrlPatterns(COMMENT_FILTER_PATTERNS);
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        return bean;
    }
}
