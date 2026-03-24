package com.echofeed.account.interceptor;

import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.context.UserContextHolder;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import com.echofeed.account.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 统一身份认证与内部凭证拦截器：
 * <ul>
 *     <li>{@link RequireInternalToken}：通过 {@link InternalTokenValidator} 常时间比对 {@code X-Internal-Token}；</li>
 *     <li>{@link RequireAuth}：强制校验 Bearer Access Token 并将身份写入 {@link UserContextHolder}；</li>
 *     <li>{@link OptionalAuth}：未携带 Authorization 时放行游客，携带时严格校验并写入 {@link UserContextHolder}；</li>
 *     <li>所有鉴权失败统一抛出 {@link BusinessException}，交由 {@code GlobalExceptionHandler} 收口渲染。</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final AuthService authService;
    private final InternalTokenValidator internalTokenValidator;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }

        if (hasAnnotation(method, RequireInternalToken.class)) {
            internalTokenValidator.requireValidToken(request.getHeader(SecurityHeaders.HEADER_INTERNAL_TOKEN));
            return true;
        }

        if (hasAnnotation(method, RequireAuth.class)) {
            String authHeader = trimOrEmpty(request.getHeader(SecurityHeaders.HEADER_AUTHORIZATION));
            if (authHeader.isEmpty()) {
                throw BusinessException.unauthorized("缺少 Authorization 请求头");
            }
            VerifyTokenResultDTO verified = authService.verifyToken(authHeader);
            UserContextHolder.set(buildUserContext(verified, authHeader));
            return true;
        }

        if (hasAnnotation(method, OptionalAuth.class)) {
            String authHeader = trimOrEmpty(request.getHeader(SecurityHeaders.HEADER_AUTHORIZATION));
            if (!authHeader.isEmpty()) {
                VerifyTokenResultDTO verified = authService.verifyToken(authHeader);
                UserContextHolder.set(buildUserContext(verified, authHeader));
            }
        }

        return true;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex
    ) {
        UserContextHolder.clear();
    }

    private static UserContext buildUserContext(VerifyTokenResultDTO verified, String authHeader) {
        String pureToken = stripBearerPrefix(authHeader);
        Long spaceId = (verified.getPrimarySpaceId() != null && verified.getPrimarySpaceId() > 0L)
                ? verified.getPrimarySpaceId()
                : null;
        return UserContext.builder()
                .userId(verified.getUserId())
                .spaceId(spaceId)
                .role(verified.getRole())
                .username(verified.getUsername())
                .token(pureToken)
                .authenticated(true)
                .build();
    }

    private static String stripBearerPrefix(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.regionMatches(true, 0, SecurityHeaders.BEARER_PREFIX, 0, SecurityHeaders.BEARER_PREFIX.length())) {
            String stripped = trimmed.substring(SecurityHeaders.BEARER_PREFIX.length()).trim();
            return stripped.isEmpty() ? null : stripped;
        }
        return trimmed;
    }

    private static <A extends java.lang.annotation.Annotation> boolean hasAnnotation(
            HandlerMethod method,
            Class<A> annotationType
    ) {
        return AnnotatedElementUtils.hasAnnotation(method.getMethod(), annotationType)
                || AnnotatedElementUtils.hasAnnotation(method.getBeanType(), annotationType);
    }

    private static String trimOrEmpty(String value) {
        return value != null ? value.trim() : "";
    }
}
