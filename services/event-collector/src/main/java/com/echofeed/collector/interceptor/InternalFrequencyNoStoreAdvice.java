package com.echofeed.collector.interceptor;

import org.springframework.core.MethodParameter;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * 内部频控榜单响应头补充切面：
 * <ul>
 *     <li>正常 200 响应由 {@code FrequencyRankingController} 通过 {@code ResponseEntity.ok().cacheControl(CacheControl.noStore())} 直接声明；</li>
 *     <li>对经由全局异常处理器输出的 400/401/503 错误响应自动补齐唯一 {@code Cache-Control: no-store}，避免重复写入响应头且防止敏感路径被缓存。</li>
 * </ul>
 */
@RestControllerAdvice
public class InternalFrequencyNoStoreAdvice implements ResponseBodyAdvice<Object> {

    private static final String INTERNAL_FREQUENCY_PATH_PREFIX = "/internal/v1/events/frequency/";

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(
            Object body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response
    ) {
        String path = request.getURI().getPath();
        if (path != null
                && path.startsWith(INTERNAL_FREQUENCY_PATH_PREFIX)
                && !response.getHeaders().containsKey(HttpHeaders.CACHE_CONTROL)) {
            response.getHeaders().setCacheControl(CacheControl.noStore());
        }
        return body;
    }
}
