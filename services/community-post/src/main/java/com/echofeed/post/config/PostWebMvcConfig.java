package com.echofeed.post.config;

import com.echofeed.post.interceptor.PostAuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.openapitools.jackson.nullable.JsonNullableModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 拦截器与 Jackson 扩展模块注册配置：
 * <ul>
 *     <li>挂载 {@link PostAuthInterceptor} 负责声明式接口鉴权；</li>
 *     <li>注册 {@link JsonNullableModule} 支持显式传入 {@code null} 与省略字段的语义区分。</li>
 * </ul>
 */
@Configuration
@RequiredArgsConstructor
public class PostWebMvcConfig implements WebMvcConfigurer {

    private final PostAuthInterceptor postAuthInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(postAuthInterceptor)
                .addPathPatterns("/api/**", "/internal/**")
                .excludePathPatterns("/healthz", "/actuator/**", "/v3/api-docs/**", "/swagger-ui/**");
    }

    /**
     * 静态注册 {@link JsonNullableModule}，避免 Jackson 自动装配收集 Module 时提前实例化当前 WebMvcConfigurer 引发循环依赖。
     */
    @Bean
    public static JsonNullableModule jsonNullableModule() {
        return new JsonNullableModule();
    }
}
