package com.echofeed.gateway.config;

import io.github.kuebyte.base.security.context.ContextPropagatingTaskDecorator;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.interceptor.ChannelAdmissionInterceptor;
import com.echofeed.gateway.interceptor.ChannelCommentGateInterceptor;
import com.echofeed.gateway.interceptor.CommentRequestSizeLimitFilter;
import com.echofeed.gateway.interceptor.GatewayAuthInterceptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Clock;
import java.util.List;

/**
 * 社区网关核心基础设施装配配置：
 * <ul>
 *     <li>声明统一时钟源与带 {@link ContextPropagatingTaskDecorator} 的 Spring 托管虚拟线程执行器；</li>
 *     <li>注册符合 W3C 规范的 Spring 标准 CORS 过滤器与评论有界流体积保护过滤器；</li>
 *     <li>按固定顺序挂载鉴权、频道准入与评论开关门禁拦截器链（所有业务组件与 OpenFeign 客户端均自动装配）。</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(GatewayProperties.class)
public class GatewayConfiguration implements WebMvcConfigurer {

    /**
     * Feed 并发聚合专用 Spring 托管虚拟线程执行器 Bean 名称
     */
    public static final String GATEWAY_VIRTUAL_EXECUTOR_BEAN = "gatewayVirtualTaskExecutor";

    private final ObjectProvider<GatewayAuthInterceptor> authInterceptorProvider;
    private final ObjectProvider<ChannelAdmissionInterceptor> admissionInterceptorProvider;
    private final ObjectProvider<ChannelCommentGateInterceptor> commentGateInterceptorProvider;

    public GatewayConfiguration(
            ObjectProvider<GatewayAuthInterceptor> authInterceptorProvider,
            ObjectProvider<ChannelAdmissionInterceptor> admissionInterceptorProvider,
            ObjectProvider<ChannelCommentGateInterceptor> commentGateInterceptorProvider
    ) {
        this.authInterceptorProvider = authInterceptorProvider;
        this.admissionInterceptorProvider = admissionInterceptorProvider;
        this.commentGateInterceptorProvider = commentGateInterceptorProvider;
    }

    /**
     * 注册系统默认时区（Asia/Shanghai）时钟 Bean，便于服务层与单元测试统一注入时间源。
     */
    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock gatewayClock() {
        return Clock.system(CommunityConstants.DEFAULT_ZONE);
    }

    /**
     * 注册 Spring 托管的 JDK 21 虚拟线程异步执行器：
     * 挂载 {@link ContextPropagatingTaskDecorator} 自动透传 {@code UserContext} 与 SLF4J MDC，
     * 并配置优雅停机终止等待超时，彻底替代未托管虚拟线程池。
     */
    @Bean(name = GATEWAY_VIRTUAL_EXECUTOR_BEAN)
    @ConditionalOnMissingBean(name = GATEWAY_VIRTUAL_EXECUTOR_BEAN)
    public AsyncTaskExecutor gatewayVirtualTaskExecutor(
            ObjectProvider<ContextPropagatingTaskDecorator> taskDecoratorProvider
    ) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("gateway-vt-");
        executor.setVirtualThreads(true);
        executor.setTaskTerminationTimeout(15_000L);
        executor.setTaskDecorator(taskDecoratorProvider.getIfAvailable(ContextPropagatingTaskDecorator::new));
        return executor;
    }

    /**
     * 注册符合 W3C 规范的 Spring 标准 CORS 过滤器：
     * 带 Origin 头时按白名单模式精确回显具体源并允许凭据，无 Origin 头时不输出非法通配与凭据组合。
     */
    @Bean
    @ConditionalOnMissingBean(name = "gatewayCorsFilterRegistration")
    public FilterRegistrationBean<CorsFilter> gatewayCorsFilterRegistration(GatewayProperties properties) {
        CorsConfiguration corsConfig = new CorsConfiguration();
        corsConfig.setAllowedOriginPatterns(properties.getCors().effectiveAllowedOriginPatterns());
        corsConfig.setAllowCredentials(true);
        corsConfig.setAllowedHeaders(List.of("*"));
        corsConfig.setAllowedMethods(List.of("POST", "OPTIONS", "GET", "PUT", "DELETE"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", corsConfig);

        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new CorsFilter(source));
        registration.setName("gatewayCorsFilter");
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /**
     * 注册评论/互动提醒有界请求体流过滤器，防止超大 chunked 报文引发内存放大。
     */
    @Bean
    @ConditionalOnMissingBean(name = "commentRequestSizeLimitFilterRegistration")
    public FilterRegistrationBean<CommentRequestSizeLimitFilter> commentRequestSizeLimitFilterRegistration(
            GatewayProperties properties
    ) {
        FilterRegistrationBean<CommentRequestSizeLimitFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new CommentRequestSizeLimitFilter(properties::effectiveCommentMaxBodyBytes));
        registration.setName("commentRequestSizeLimitFilter");
        registration.addUrlPatterns("/api/v1/community/comments/*", "/api/v1/community/comments",
                "/api/v1/community/interaction-reminders/*", "/api/v1/community/interaction-reminders");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 30);
        return registration;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 严格保持顺序：鉴权 -> 频道准入门禁 -> 频道评论开关门禁
        GatewayAuthInterceptor auth = authInterceptorProvider.getIfAvailable();
        ChannelAdmissionInterceptor admission = admissionInterceptorProvider.getIfAvailable();
        ChannelCommentGateInterceptor commentGate = commentGateInterceptorProvider.getIfAvailable();
        if (auth != null) {
            registry.addInterceptor(auth).addPathPatterns("/api/**");
        }
        if (admission != null) {
            registry.addInterceptor(admission).addPathPatterns("/api/**");
        }
        if (commentGate != null) {
            registry.addInterceptor(commentGate).addPathPatterns("/api/**");
        }
    }
}
