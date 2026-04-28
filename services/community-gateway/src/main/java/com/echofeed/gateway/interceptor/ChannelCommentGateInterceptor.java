package com.echofeed.gateway.interceptor;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.context.UserContextHolder;
import com.echofeed.gateway.exception.GatewayAccessDeniedException;
import com.echofeed.gateway.metrics.GatewayMetrics;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 频道级评论开关门禁拦截器：
 * 完全由路由注解 {@link GatewayAccess#commentGate()} 驱动（消除路径前缀硬编码），
 * 本人删评与互动提醒注解声明 {@code commentGate = false} 自动放行。
 */
@Slf4j
@Component
public class ChannelCommentGateInterceptor implements HandlerInterceptor {

    private final GatewayMetrics metrics;

    @Autowired
    public ChannelCommentGateInterceptor(ObjectProvider<GatewayMetrics> metricsProvider) {
        this(metricsProvider != null ? metricsProvider.getIfAvailable(GatewayMetrics::noop) : GatewayMetrics.noop());
    }

    public ChannelCommentGateInterceptor(GatewayMetrics metrics) {
        this.metrics = metrics != null ? metrics : GatewayMetrics.noop();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        GatewayAccess access = GatewayAuthInterceptor.resolveAccessAnnotation(hm);
        if (access == null || !access.commentGate()) {
            return true;
        }
        if (GatewayChannelContext.isCommentsEnabled()) {
            metrics.recordChannelCommentGate("allowed");
            return true;
        }

        UserContext userContext = UserContextHolder.get();
        Long spaceId = userContext != null ? userContext.getSpaceId() : null;
        log.info("频道评论开关拦截 space_id={} path={}", spaceId, request.getRequestURI());
        metrics.recordChannelCommentGate("blocked");
        throw GatewayAccessDeniedException.commentsDisabled();
    }
}
