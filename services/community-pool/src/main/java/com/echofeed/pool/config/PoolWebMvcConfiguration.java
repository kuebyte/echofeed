package com.echofeed.pool.config;

import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.interceptor.InternalTokenInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 内容池 Web MVC 拦截器配置：仅在 {@code all} / {@code api} Profile 下为 {@code /internal/**} 挂载内部令牌校验拦截器。
 */
@Configuration
@ConditionalOnPoolRole(PoolRole.API)
@RequiredArgsConstructor
public class PoolWebMvcConfiguration implements WebMvcConfigurer {

    private final InternalTokenInterceptor internalTokenInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(internalTokenInterceptor)
                .addPathPatterns("/internal/**");
    }
}
