package com.echofeed.post.interceptor;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.context.UserContextHolder;
import com.echofeed.post.common.AuthContext;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.manager.AccountManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.lang.annotation.Annotation;

/**
 * community-post 统一鉴权拦截器：
 * 按控制器/方法上的声明式注解完成管理员、登录用户、C 端点赞收紧鉴权、可选登录态及内部服务凭证校验，
 * 并统一维护 {@link UserContextHolder} 生命周期（控制器层不再接触 {@code HttpServletRequest}）。
 */
@Component
@RequiredArgsConstructor
public class PostAuthInterceptor implements HandlerInterceptor {

    private final AccountManager accountManager;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        UserContextHolder.clear();

        if (findAnnotation(method, RequireInternalService.class) != null) {
            String internalToken = AuthContext.singleHeader(request, AuthContext.HEADER_X_INTERNAL_TOKEN);
            String serviceName = AuthContext.singleHeader(request, resolveServiceNameHeader());
            String serviceToken = AuthContext.singleHeader(request, resolveServiceTokenHeader());
            accountManager.requireInternalService(internalToken, serviceName, serviceToken);
            return true;
        }

        if (findAnnotation(method, RequireAdmin.class) != null) {
            String authHeader = AuthContext.singleHeader(request, AuthContext.HEADER_AUTHORIZATION);
            long headerSpaceId = safeHeaderSpaceId(request);
            UserContext admin = accountManager.requireAdmin(authHeader, headerSpaceId);
            UserContextHolder.set(admin);
            return true;
        }

        RequireUser requireUser = findAnnotation(method, RequireUser.class);
        if (requireUser != null) {
            String authHeader = AuthContext.singleHeader(request, AuthContext.HEADER_AUTHORIZATION);
            long headerSpaceId = safeHeaderSpaceId(request);
            if (requireUser.verifyRemote()) {
                AccountManager.VerifiedUser verified = accountManager.requireVerifiedUser(authHeader, headerSpaceId);
                UserContextHolder.set(verified.toUserContext(authHeader));
            } else {
                UserContext user = accountManager.requireLocalUser(authHeader, headerSpaceId);
                UserContextHolder.set(user);
            }
            return true;
        }

        if (findAnnotation(method, RequireLikeAuth.class) != null) {
            UserContext ctx = resolveTightenedLikeUser(request);
            UserContextHolder.set(ctx);
            return true;
        }

        if (findAnnotation(method, OptionalUser.class) != null) {
            UserContext optional = resolveOptionalUser(request);
            if (optional != null) {
                UserContextHolder.set(optional);
            }
            return true;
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

    /**
     * C 端点赞安全收紧鉴权：仅认可有效 JWT 或经过内部服务凭证校验的网关透传 {@code X-User-Id}。
     */
    private UserContext resolveTightenedLikeUser(HttpServletRequest request) {
        String authHeader = AuthContext.singleHeader(request, AuthContext.HEADER_AUTHORIZATION);
        long headerSpaceId = safeHeaderSpaceId(request);
        if (!authHeader.isEmpty()) {
            AccountManager.VerifiedUser verified = accountManager.requireVerifiedUser(authHeader, headerSpaceId);
            return verified.toUserContext(authHeader);
        }
        String internalToken = AuthContext.singleHeader(request, AuthContext.HEADER_X_INTERNAL_TOKEN);
        String serviceName = AuthContext.singleHeader(request, resolveServiceNameHeader());
        String serviceToken = AuthContext.singleHeader(request, resolveServiceTokenHeader());
        if (accountManager.isValidInternalCaller(internalToken, serviceName, serviceToken)) {
            long trustedUid = AuthContext.parseUserIdHeader(request);
            if (trustedUid > 0L) {
                return UserContext.builder()
                        .userId(trustedUid)
                        .spaceId(headerSpaceId > 0L ? headerSpaceId : null)
                        .authenticated(true)
                        .build();
            }
        }
        throw new BusinessException(PostErrorCode.UN_LOGIN, "未登录，请提供有效的认证令牌");
    }

    private UserContext resolveOptionalUser(HttpServletRequest request) {
        String authHeader;
        try {
            authHeader = AuthContext.singleHeader(request, AuthContext.HEADER_AUTHORIZATION);
        } catch (BusinessException ex) {
            return null;
        }
        if (authHeader.isEmpty()) {
            return null;
        }
        long headerSpaceId = safeHeaderSpaceId(request);
        return accountManager.parseOptionalUser(authHeader, headerSpaceId);
    }

    private String resolveServiceNameHeader() {
        String configured = accountManager != null ? accountManager.getServiceNameHeader() : null;
        return (configured != null && !configured.isBlank()) ? configured : AuthContext.HEADER_SERVICE_NAME;
    }

    private String resolveServiceTokenHeader() {
        String configured = accountManager != null ? accountManager.getServiceTokenHeader() : null;
        return (configured != null && !configured.isBlank()) ? configured : AuthContext.HEADER_SERVICE_TOKEN;
    }

    private static long safeHeaderSpaceId(HttpServletRequest request) {
        long parsed = AuthContext.parseSpaceIdHeader(request);
        return Math.max(parsed, 0L);
    }

    private static <A extends Annotation> A findAnnotation(HandlerMethod method, Class<A> annotationType) {
        A onMethod = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), annotationType);
        if (onMethod != null) {
            return onMethod;
        }
        return AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), annotationType);
    }
}
