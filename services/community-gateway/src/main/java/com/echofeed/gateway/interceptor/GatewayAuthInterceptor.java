package com.echofeed.gateway.interceptor;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.context.UserContextHolder;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import com.echofeed.gateway.config.GatewayProperties;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.exception.CommentGatewayException;
import com.echofeed.gateway.exception.GatewayAccessDeniedException;
import com.echofeed.gateway.manager.AccountManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

/**
 * 统一鉴权拦截器：根据控制器方法上的 {@link GatewayAccess} 声明执行
 * {@code OPTIONAL}、{@code REQUIRED} 与 {@code COMMENT} 鉴权，并将认证结果写入 {@link UserContextHolder}。
 * <p>
 * 严禁在拦截器中直接写 Servlet 响应流，所有鉴权拒绝均抛出受控异常交由 {@code GatewayExceptionHandler} 统一渲染。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GatewayAuthInterceptor implements HandlerInterceptor {

    private final AccountManager accountManager;
    private final GatewayProperties gatewayProperties;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        GatewayAccess access = resolveAccessAnnotation(hm);
        if (access == null || access.auth() == AuthMode.NONE) {
            return true;
        }
        return switch (access.auth()) {
            case OPTIONAL -> handleOptionalAuth(request);
            case REQUIRED -> handleRequireAuth(request);
            case COMMENT -> handleCommentAuth(request);
            case NONE -> true;
        };
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        GatewayChannelContext.clear();
        UserContextHolder.clear();
    }

    /**
     * OptionalAuth：无 Authorization 且允许游客时绑定匿名上下文放行；携带 Authorization 时必须通过严格验签。
     */
    private boolean handleOptionalAuth(HttpServletRequest request) {
        String token = request.getHeader(SecurityHeaders.HEADER_AUTHORIZATION);
        String trimmed = token != null ? token.trim() : "";
        if (trimmed.isEmpty()) {
            if (!gatewayProperties.getAuth().isAllowGuestFeed()) {
                log.warn("OptionalAuth: 游客浏览已关闭且缺少 Authorization 头 path={}", request.getRequestURI());
                throw GatewayAccessDeniedException.unlogin("未提供认证 token");
            }
            UserContextHolder.set(UserContext.anonymous());
            return true;
        }
        verifyAndBindStandard(request, trimmed);
        return true;
    }

    /**
     * RequireAuth：强制校验 Authorization Bearer Token。
     */
    private boolean handleRequireAuth(HttpServletRequest request) {
        String token = request.getHeader(SecurityHeaders.HEADER_AUTHORIZATION);
        String trimmed = token != null ? token.trim() : "";
        if (trimmed.isEmpty()) {
            log.warn("RequireAuth: 缺少 Authorization 请求头 path={}", request.getRequestURI());
            throw GatewayAccessDeniedException.unlogin("未提供认证 token");
        }
        verifyAndBindStandard(request, trimmed);
        return true;
    }

    private void verifyAndBindStandard(HttpServletRequest request, String token) {
        if (token.length() > AccountManager.MAX_TOKEN_LENGTH) {
            throw GatewayAccessDeniedException.unlogin("认证 token 格式非法");
        }
        SpaceHeaderParse spaceHeader = parseOptionalSpaceIdHeader(request);
        if (!spaceHeader.valid()) {
            throw GatewayAccessDeniedException.invalidSpaceHeader();
        }
        if (accountManager == null) {
            throw GatewayAccessDeniedException.identityUnavailable();
        }
        try {
            UserContext verified = accountManager.verifyToken(token, spaceHeader.spaceId());
            if (verified == null || !verified.isAuthenticated()
                    || verified.getUserId() == null || verified.getUserId() <= 0L) {
                throw GatewayAccessDeniedException.unlogin("认证失败");
            }
            UserContextHolder.set(verified);
        } catch (GatewayAccessDeniedException ex) {
            throw ex;
        } catch (BusinessException ex) {
            String msg = (ex.getMessage() != null && !ex.getMessage().isBlank())
                    ? "认证失败：" + ex.getMessage()
                    : "认证失败";
            throw GatewayAccessDeniedException.unlogin(msg);
        }
    }

    /**
     * CommentAuth：评论与互动提醒专用严格鉴权（校验查询串/请求体长度上限、单值 scene、单值 Bearer 头与 X-Space-Id）。
     */
    private boolean handleCommentAuth(HttpServletRequest request) {
        int maxInput = gatewayProperties.effectiveCommentMaxBodyBytes();
        String rawQuery = request.getQueryString();
        if (request.getContentLengthLong() > maxInput
                || (rawQuery != null && rawQuery.getBytes(StandardCharsets.UTF_8).length > maxInput)) {
            throw CommentGatewayException.requestTooLarge();
        }

        // 校验 scene 查询参数（缺省 discover，仅允许单值 discover 或 featured）
        String[] scenes = request.getParameterValues("scene");
        if (scenes != null) {
            if (scenes.length != 1
                    || (!CommunityConstants.SCENE_DISCOVER.equals(scenes[0])
                    && !CommunityConstants.SCENE_FEATURED.equals(scenes[0]))) {
                throw CommentGatewayException.ofReason("invalid_scene");
            }
        }

        // 严格要求仅存在 1 个 Authorization 请求头且以 "Bearer " 开头
        List<String> authHeaders = request.getHeaders(SecurityHeaders.HEADER_AUTHORIZATION) != null
                ? Collections.list(request.getHeaders(SecurityHeaders.HEADER_AUTHORIZATION))
                : List.of();
        if (authHeaders.size() != 1) {
            throw CommentGatewayException.ofReason("unauthenticated");
        }
        String token = authHeaders.get(0);
        if (token == null
                || !token.startsWith(SecurityHeaders.BEARER_PREFIX)
                || token.length() > AccountManager.MAX_TOKEN_LENGTH) {
            throw CommentGatewayException.ofReason("unauthenticated");
        }

        SpaceHeaderParse spaceHeader = parseOptionalSpaceIdHeader(request);
        if (!spaceHeader.valid()) {
            throw CommentGatewayException.ofReason("invalid_argument");
        }
        if (accountManager == null) {
            throw CommentGatewayException.ofReason("identity_unavailable");
        }

        try {
            UserContext verified = accountManager.verifyToken(token, spaceHeader.spaceId());
            if (verified == null || !verified.isAuthenticated()
                    || verified.getUserId() == null || verified.getUserId() <= 0L) {
                throw CommentGatewayException.ofReason("permission_denied");
            }
            UserContextHolder.set(verified);
            return true;
        } catch (CommentGatewayException ex) {
            throw ex;
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == GatewayErrorCode.FORBIDDEN || ex.getCode() == CommunityConstants.CODE_FORBIDDEN) {
                throw CommentGatewayException.ofReason("permission_denied");
            }
            if (ex.getErrorCode() == GatewayErrorCode.IDENTITY_UNAVAILABLE
                    || "identity_unavailable".equals(ex.getReason())) {
                throw CommentGatewayException.ofReason("identity_unavailable");
            }
            throw CommentGatewayException.ofReason("unauthenticated");
        }
    }

    static GatewayAccess resolveAccessAnnotation(HandlerMethod hm) {
        GatewayAccess methodAnn = hm.getMethodAnnotation(GatewayAccess.class);
        if (methodAnn != null) {
            return methodAnn;
        }
        return hm.getBeanType().getAnnotation(GatewayAccess.class);
    }

    private static SpaceHeaderParse parseOptionalSpaceIdHeader(HttpServletRequest request) {
        String raw = request.getHeader(SecurityHeaders.HEADER_SPACE_ID);
        if (raw == null || raw.isBlank()) {
            return new SpaceHeaderParse(0L, true);
        }
        try {
            long id = Long.parseLong(raw.trim());
            return id > 0L ? new SpaceHeaderParse(id, true) : new SpaceHeaderParse(0L, false);
        } catch (NumberFormatException ex) {
            return new SpaceHeaderParse(0L, false);
        }
    }

    private record SpaceHeaderParse(long spaceId, boolean valid) {
    }
}
