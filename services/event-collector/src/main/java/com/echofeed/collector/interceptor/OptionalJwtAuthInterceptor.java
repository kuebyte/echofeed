package com.echofeed.collector.interceptor;

import com.echofeed.collector.config.DynamicCollectorConfigService;
import com.echofeed.collector.config.EventCollectorProperties;
import com.echofeed.collector.enums.CollectorErrorCode;
import com.echofeed.collector.manager.EventIdentitySanitizer;
import com.echofeed.collector.manager.TokenVerifier;
import com.echofeed.collector.metrics.CollectorMetrics;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.context.UserContextHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 可选 JWT 鉴权防伪造拦截器：
 * <ul>
 *     <li>携带合法 {@code Authorization: Bearer <token>}：校验并写入 {@link UserContextHolder}，供控制器通过 {@code @CurrentUser(required = false)} 注入；</li>
 *     <li>未携带 Token（游客）：{@code allow-anonymous=true} 时写入匿名上下文放行；{@code allow-anonymous=false} 时直接抛出 401 {@link BusinessException}；</li>
 *     <li>携带损坏/过期/伪造 Token：根据动态配置 {@code auth_policy.reject_invalid_token} 决定抛出 401 {@link BusinessException} 或降级为匿名上下文；</li>
 *     <li>严禁在拦截器中手写 Servlet 响应体，全部错误统一交由异常处理器渲染。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OptionalJwtAuthInterceptor implements HandlerInterceptor {

    private final TokenVerifier tokenVerifier;
    private final EventCollectorProperties properties;
    private final DynamicCollectorConfigService dynamicConfigService;
    private final CollectorMetrics metrics;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }

        String rawAuth = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (rawAuth == null || rawAuth.isBlank()) {
            boolean allowAnonymous = properties == null || properties.getAuth().isAllowAnonymous();
            if (!allowAnonymous) {
                metrics.recordAuthRejected("anonymous_forbidden");
                throw new BusinessException(CollectorErrorCode.ERR_AUTH_FAIL);
            }
            UserContextHolder.set(UserContext.anonymous());
            return true;
        }

        boolean rejectInvalid = shouldRejectInvalidToken();
        if (tokenVerifier == null) {
            log.warn("埋点 JWT 验签器未配置, reject={}", rejectInvalid);
            if (rejectInvalid) {
                metrics.recordAuthRejected("verifier_unconfigured");
                throw new BusinessException(CollectorErrorCode.ERR_AUTH_FAIL);
            }
            UserContextHolder.set(UserContext.anonymous());
            return true;
        }

        try {
            UserContext userContext = tokenVerifier.verify(rawAuth.trim());
            if (!EventIdentitySanitizer.isAuthenticatedUser(userContext)) {
                return handleInvalidToken(rejectInvalid);
            }
            UserContextHolder.set(userContext);
            return true;
        } catch (Exception ex) {
            return handleInvalidToken(rejectInvalid);
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContextHolder.clear();
    }

    private boolean handleInvalidToken(boolean rejectInvalid) {
        // 仅记录固定脱敏告警日志，严禁将原始 JWT 令牌内容写入日志
        log.warn("埋点请求 JWT 校验失败, reject={}", rejectInvalid);
        if (rejectInvalid) {
            metrics.recordAuthRejected("invalid_token");
            throw new BusinessException(CollectorErrorCode.ERR_AUTH_FAIL);
        }
        UserContextHolder.set(UserContext.anonymous());
        return true;
    }

    private boolean shouldRejectInvalidToken() {
        boolean staticDefault = properties != null && properties.getAuth().isRejectInvalidToken();
        if (dynamicConfigService != null) {
            return dynamicConfigService.current().effectiveRejectInvalidToken(staticDefault);
        }
        return staticDefault;
    }
}
