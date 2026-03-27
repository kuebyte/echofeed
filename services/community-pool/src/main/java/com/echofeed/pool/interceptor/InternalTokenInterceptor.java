package com.echofeed.pool.interceptor;

import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.config.PoolProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * {@code /internal/**} 内部服务调用令牌校验拦截器（基于 {@code base-security-starter} {@link InternalTokenValidator}）。
 * <p>
 * <ul>
 *     <li>当配置了非空 {@code base.security.internal-token} 或显式开启 {@code echofeed.pool.require-internal-token=true} 时，
 *     强制恒定时间校验 {@code X-Internal-Token} 请求头，校验失败直接抛出 401 {@code BusinessException} 由全局异常处理器统一渲染；</li>
 *     <li>当本地开发或无鉴权单测未配置内部令牌且未开启强制模式时，平滑放行避免阻断离线联调。</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.API)
@RequiredArgsConstructor
public class InternalTokenInterceptor implements HandlerInterceptor {

    private final InternalTokenValidator internalTokenValidator;
    private final PoolProperties poolProperties;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        boolean strictMode = poolProperties != null && poolProperties.isRequireInternalToken();
        boolean tokenConfigured = internalTokenValidator != null && internalTokenValidator.hasSharedInternalToken();
        if (!strictMode && !tokenConfigured) {
            return true;
        }
        String actualToken = request.getHeader(SecurityHeaders.HEADER_INTERNAL_TOKEN);
        if (internalTokenValidator == null) {
            throw io.github.kuebyte.base.core.exception.BusinessException.unauthorized("服务端未装配内部调用令牌校验器");
        }
        internalTokenValidator.requireValidToken(actualToken);
        return true;
    }
}
