package com.echofeed.collector.config;

import com.echofeed.collector.interceptor.CollectorTraceHeaderFilter;
import com.echofeed.collector.interceptor.InternalTokenInterceptor;
import com.echofeed.collector.interceptor.OptionalJwtAuthInterceptor;
import com.echofeed.collector.interceptor.RequestBodySizeLimitFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Web MVC 拦截器、单次流消息转换器与 Servlet 过滤器装配配置：
 * <ul>
 *     <li>{@code /api/v1/events/**} 挂载可选 JWT 防伪造拦截器（设置 {@code UserContextHolder}）；</li>
 *     <li>{@code /internal/v1/events/frequency/**} 挂载内部 {@code X-Internal-Token} 鉴权拦截器；</li>
 *     <li>优先注册 {@link EventPayloadHttpMessageConverter}，兼容 {@code application/json} 与 {@code sendBeacon} {@code text/plain} 单次解析；</li>
 *     <li>{@code /healthz} 绕过全部业务鉴权拦截器。</li>
 * </ul>
 */
@Configuration
@RequiredArgsConstructor
public class CollectorWebConfig implements WebMvcConfigurer {

    private final OptionalJwtAuthInterceptor optionalJwtAuthInterceptor;
    private final InternalTokenInterceptor internalTokenInterceptor;
    private final EventPayloadHttpMessageConverter eventPayloadHttpMessageConverter;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(optionalJwtAuthInterceptor)
                .addPathPatterns("/api/v1/events/**");
        registry.addInterceptor(internalTokenInterceptor)
                .addPathPatterns("/internal/v1/events/frequency/**");
    }

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        // 置于转换器链首位，仅接管 SingleEventReportDTO 与 BatchEventReportDTO，优先于默认 Jackson 与 String 转换器
        converters.add(0, eventPayloadHttpMessageConverter);
    }

    /**
     * 在 TraceIdFilter (HIGHEST_PRECEDENCE + 10) 之后注册 X-Span-Id 链路响应头补充过滤器。
     */
    @Bean
    public FilterRegistrationBean<CollectorTraceHeaderFilter> collectorTraceHeaderFilterRegistration() {
        FilterRegistrationBean<CollectorTraceHeaderFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new CollectorTraceHeaderFilter());
        registration.setName("collectorTraceHeaderFilter");
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 15);
        return registration;
    }

    /**
     * 注册符合 W3C 规范的 Spring 标准 CORS 过滤器：
     * 带 Origin 头时按白名单模式精确回显具体源并允许凭据，无 Origin 头时不输出非法通配与凭据组合。
     */
    @Bean
    public FilterRegistrationBean<CorsFilter> collectorCorsFilterRegistration(EventCollectorProperties properties) {
        CorsConfiguration corsConfig = new CorsConfiguration();
        corsConfig.setAllowedOriginPatterns(properties.getCors().effectiveAllowedOriginPatterns());
        corsConfig.setAllowCredentials(true);
        corsConfig.setAllowedHeaders(List.of("*"));
        corsConfig.setAllowedMethods(List.of("POST", "OPTIONS", "GET", "PUT", "DELETE"));
        corsConfig.setExposedHeaders(List.of("X-Trace-Id", "X-Request-Id", "X-Span-Id"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", corsConfig);

        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new CorsFilter(source));
        registration.setName("collectorCorsFilter");
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 18);
        return registration;
    }

    /**
     * 在链路、CORS 与上下文清理过滤器之后注册入口请求体体积上限过滤器，
     * 确保观测与拦截全模式防 OOM 且 413 响应保留完整链路与 CORS 头。
     */
    @Bean
    public FilterRegistrationBean<RequestBodySizeLimitFilter> collectorRequestBodySizeLimitFilterRegistration(
            EventCollectorProperties properties,
            ObjectMapper objectMapper
    ) {
        FilterRegistrationBean<RequestBodySizeLimitFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new RequestBodySizeLimitFilter(properties::effectiveMaxRequestBodyBytes, objectMapper));
        registration.setName("collectorRequestBodySizeLimitFilter");
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 25);
        return registration;
    }
}
