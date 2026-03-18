package com.echofeed.collector.interceptor;

import com.echofeed.collector.metrics.CollectorMetrics;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 内部监控接口鉴权拦截器（拦截 {@code /internal/v1/events/frequency/**}）：
 * <ul>
 *     <li>复用 {@code base-security-starter} 的 {@link InternalTokenValidator} 执行恒定时间比对校验 {@code X-Internal-Token}；</li>
 *     <li>校验失败直接抛出 401 {@code BusinessException} 交由全局异常处理器输出标准 {@code ApiResponse}，严禁手写 Servlet 响应体。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InternalTokenInterceptor implements HandlerInterceptor {

    private final InternalTokenValidator internalTokenValidator;
    private final CollectorMetrics metrics;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }

        if (!internalTokenValidator.hasSharedInternalToken()) {
            log.warn("内部监控接口拒绝访问: 服务端未配置内部调用令牌");
            metrics.recordAuthRejected("internal_token_unconfigured");
            internalTokenValidator.requireValidToken(null);
        }

        String provided = request.getHeader(SecurityHeaders.HEADER_INTERNAL_TOKEN);
        if (!internalTokenValidator.isValidToken(provided)) {
            log.warn("内部监控接口拒绝访问: 无效的 X-Internal-Token");
            metrics.recordAuthRejected("invalid_internal_token");
            internalTokenValidator.requireValidToken(provided);
        }
        return true;
    }
}
