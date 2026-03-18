package com.echofeed.collector.interceptor;

import io.github.kuebyte.base.core.trace.TraceConstants;
import io.github.kuebyte.base.core.trace.TraceContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 链路响应头补充过滤器：
 * 在 {@code TraceIdFilter} 回写 {@code X-Trace-Id} / {@code X-Request-Id} 的基础上，
 * 补充回写当前请求的 {@code X-Span-Id} 响应头，保证预检、正常与异常响应的完整链路可观测性。
 */
public class CollectorTraceHeaderFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String spanId = TraceContext.currentSpanId();
        if (spanId != null && !spanId.isBlank()) {
            response.setHeader(TraceConstants.HEADER_X_SPAN_ID, spanId);
        }
        filterChain.doFilter(request, response);
    }
}
