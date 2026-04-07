package com.echofeed.post.common;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import com.echofeed.post.enums.PostErrorCode;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Collections;
import java.util.List;

/**
 * HTTP 请求头常量与重复头防护工具（供拦截器与评论模块共用，避免请求头走私）。
 */
public final class AuthContext {

    public static final String HEADER_AUTHORIZATION = "Authorization";
    public static final String HEADER_X_USER_ID = "X-User-Id";
    public static final String HEADER_X_SPACE_ID = "X-Space-Id";
    public static final String HEADER_X_REQUEST_ID = "X-Request-Id";
    public static final String HEADER_X_INTERNAL_TOKEN = "X-Internal-Token";
    public static final String HEADER_IDEMPOTENCY_KEY = "X-Idempotency-Key";
    public static final String HEADER_SERVICE_NAME = SecurityHeaders.HEADER_SERVICE_NAME;
    public static final String HEADER_SERVICE_TOKEN = SecurityHeaders.HEADER_SERVICE_TOKEN;

    private AuthContext() {
    }

    /**
     * 读取唯一请求头值；若存在多个重复请求头则抛出参数非法异常，防止请求头走私。
     */
    public static String singleHeader(HttpServletRequest request, String name) {
        if (request == null) {
            return "";
        }
        List<String> values = Collections.list(request.getHeaders(name));
        if (values.isEmpty()) {
            return "";
        }
        if (values.size() > 1) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "不允许重复传递请求头: " + name);
        }
        String value = values.getFirst();
        return value != null ? value.trim() : "";
    }

    /**
     * 判断请求头是否存在重复值（不抛异常，供评论鉴权映射专用错误码）。
     */
    public static boolean hasDuplicateHeader(HttpServletRequest request, String name) {
        if (request == null) {
            return false;
        }
        return Collections.list(request.getHeaders(name)).size() > 1;
    }

    /**
     * 从 X-Space-Id 读取正整数空间 ID（缺失返回 0，非法返回 -1）。
     */
    public static long parseSpaceIdHeader(HttpServletRequest request) {
        String raw = singleHeader(request, HEADER_X_SPACE_ID);
        if (raw.isEmpty()) {
            return 0L;
        }
        try {
            long parsed = Long.parseLong(raw);
            return parsed > 0L ? parsed : -1L;
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }

    /**
     * 安全解析 X-Space-Id（缺失或非法统一回退为 0）。
     */
    public static long parseSpaceIdOrZero(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            long parsed = Long.parseLong(raw.trim());
            return parsed > 0L ? parsed : 0L;
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    /**
     * 解析 X-User-Id 为正整数（缺失返回 0，非法返回 -1）。
     */
    public static long parseUserIdHeader(HttpServletRequest request) {
        String raw = singleHeader(request, HEADER_X_USER_ID);
        if (raw.isEmpty()) {
            return 0L;
        }
        try {
            long parsed = Long.parseLong(raw);
            return parsed > 0L ? parsed : -1L;
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }

    /**
     * 读取 X-Request-Id（不存在则返回空串）。
     */
    public static String requestId(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        String v = request.getHeader(HEADER_X_REQUEST_ID);
        return v != null ? v.trim() : "";
    }
}
