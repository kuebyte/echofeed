package com.echofeed.post.comment.interceptor;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.context.UserContextHolder;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.enums.CommentScene;
import com.echofeed.post.comment.manager.CommentIdentityManager;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.echofeed.post.common.AuthContext;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 评论子域声明式鉴权、严格协议校验与统一指标拦截器：
 * <ul>
 *     <li>严格在 {@code PostAuthInterceptor} 之后执行（注册顺序 {@code order = 100}），避免被全局拦截器清空上下文；</li>
 *     <li>统一收口查询参数白名单与重复键拦截、单值请求头重复校验、请求体/查询串 64 KiB 上限、场景合法性、精选能力位校验与认证鉴权；</li>
 *     <li>认证通过后同时写入 {@link UserContextHolder}（供控制器 {@code @CurrentUser} 注入）与 {@link CommentActorContext}；</li>
 *     <li>在 {@code afterCompletion} 补记冻结指标 {@code community.comment.operation.duration} 并彻底清理线程上下文。</li>
 * </ul>
 */
@Component
public class CommentAuthInterceptor implements HandlerInterceptor {

    private final CommentIdentityManager identityManager;
    private final CommentSettingsManager settingsManager;
    private final MeterRegistry meterRegistry;

    @Autowired
    public CommentAuthInterceptor(
            CommentIdentityManager identityManager,
            CommentSettingsManager settingsManager,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this(
                identityManager,
                settingsManager,
                meterRegistryProvider != null ? meterRegistryProvider.getIfAvailable() : null
        );
    }

    /**
     * 供单元测试直接构造。
     */
    public CommentAuthInterceptor(
            CommentIdentityManager identityManager,
            CommentSettingsManager settingsManager,
            MeterRegistry meterRegistry
    ) {
        this.identityManager = identityManager;
        this.settingsManager = settingsManager;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        CommentUserAuth userAuth = handlerMethod.getMethodAnnotation(CommentUserAuth.class);
        CommentAdminAuth adminAuth = handlerMethod.getMethodAnnotation(CommentAdminAuth.class);
        if (userAuth == null && adminAuth == null) {
            return true;
        }

        CommentActorContext.RequestState state = new CommentActorContext.RequestState();
        state.setStartNanos(System.nanoTime());
        state.setRequestId(extractRequestId(request));
        state.setDeadline(settingsManager.computeRequestDeadline());
        state.setOperation(userAuth != null ? userAuth.operation() : adminAuth.operation());
        state.setScene(adminAuth != null && !adminAuth.postScoped()
                ? adminAuth.scene().getValue()
                : CommentConstants.SCENE_DISCOVER);
        CommentActorContext.set(state);

        // 1. 请求体与查询串 64 KiB 硬上限预检
        int maxBodyBytes = settingsManager.requestBodyMaxBytes();
        long contentLength = request.getContentLengthLong();
        if (contentLength > maxBodyBytes) {
            throw CommentErrorCode.REQUEST_TOO_LARGE.toException();
        }
        String rawQuery = request.getQueryString();
        if (rawQuery != null && rawQuery.getBytes(StandardCharsets.UTF_8).length > maxBodyBytes) {
            throw CommentErrorCode.REQUEST_TOO_LARGE.toException();
        }

        // 2. 严格校验查询参数（拒绝未声明键与重复键）并解析 scene
        boolean allowSceneParam = userAuth != null || adminAuth.postScoped();
        Set<String> allowedParams = buildAllowedParams(
                userAuth != null ? userAuth.allowedQueryParams() : adminAuth.allowedQueryParams(),
                allowSceneParam
        );
        Map<String, String> queryParams = parseAndValidateQueryParams(request, allowedParams);

        String resolvedScene;
        if (allowSceneParam) {
            resolvedScene = resolveSceneFromQuery(queryParams);
        } else {
            resolvedScene = adminAuth.scene().getValue();
        }
        state.setScene(resolvedScene);

        CommentOperationType effectiveOp = resolveEffectiveOperation(
                userAuth != null ? userAuth.operation() : adminAuth.operation(),
                resolvedScene
        );
        state.setOperation(effectiveOp);

        // 3. 精选场景禁用操作拦截（如 replies / reminders / comment-pin）
        if (CommentScene.isFeatured(resolvedScene) && !effectiveOp.isFeaturedAllowed()) {
            throw CommentErrorCode.PERMISSION_DENIED.toException();
        }

        // 4. 严格校验单值请求头（重复头直接报 invalid_argument，非法 X-Space-Id 报 401 unauthenticated）
        String serviceNameHeader = resolveServiceNameHeader();
        String serviceTokenHeader = resolveServiceTokenHeader();
        String authorization = singleHeaderValue(request, AuthContext.HEADER_AUTHORIZATION);
        String serviceName = singleHeaderValue(request, serviceNameHeader);
        String serviceToken = singleHeaderValue(request, serviceTokenHeader);
        boolean serviceHeadersPresent = hasHeader(request, serviceNameHeader)
                || hasHeader(request, serviceTokenHeader);
        long headerSpaceId = parseHeaderSpaceId(request);

        // 5. 调用身份管理器完成认证与权限位装配
        CommentActor actor;
        if (userAuth != null) {
            actor = identityManager.authenticateUser(
                    serviceName, serviceToken, authorization, headerSpaceId, resolvedScene);
        } else {
            actor = identityManager.authenticateAdmin(
                    serviceName, serviceToken, serviceHeadersPresent, authorization, headerSpaceId, effectiveOp);
        }
        state.setActor(actor);
        state.setPreHandleCompleted(true);

        // 同步写入标准 UserContextHolder，供 Controller 层 @CurrentUser UserContext 原生注入
        UserContextHolder.set(toUserContext(actor, authorization, adminAuth != null));
        return true;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex
    ) {
        try {
            CommentActorContext.RequestState state = CommentActorContext.get();
            if (state != null && !state.isMetricRecorded()) {
                if (ex == null) {
                    recordDuration(state.getOperation(), state.getScene(), "success", "", state.getStartNanos());
                } else {
                    recordDuration(state.getOperation(), state.getScene(), "error",
                            CommentConstants.REASON_INTERNAL_ERROR, state.getStartNanos());
                }
                state.setMetricRecorded(true);
            }
        } finally {
            CommentActorContext.clear();
            UserContextHolder.clear();
        }
    }

    /**
     * 供异常处理器在返回错误响应时统一记录失败指标（保证单次请求只记一次）。
     */
    public void recordErrorMetric(CommentActorContext.RequestState state, String reason) {
        if (state == null || state.isMetricRecorded()) {
            return;
        }
        recordDuration(
                state.getOperation(),
                state.getScene(),
                "error",
                reason != null ? reason : CommentConstants.REASON_INTERNAL_ERROR,
                state.getStartNanos()
        );
        state.setMetricRecorded(true);
    }

    private void recordDuration(
            CommentOperationType operation,
            String scene,
            String outcome,
            String reason,
            long startNanos
    ) {
        if (meterRegistry == null || operation == null) {
            return;
        }
        long elapsedNanos = Math.max(0L, System.nanoTime() - startNanos);
        Timer.builder(CommentConstants.METRIC_OPERATION_DURATION)
                .tag("operation", operation.getMetricTag())
                .tag("scene", CommentScene.metricTag(scene))
                .tag("outcome", outcome)
                .tag("reason", reason != null ? reason : "")
                .register(meterRegistry)
                .record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    private static Set<String> buildAllowedParams(String[] declared, boolean allowScene) {
        Set<String> allowed = new HashSet<>();
        if (allowScene) {
            allowed.add("scene");
        }
        if (declared != null) {
            Collections.addAll(allowed, declared);
        }
        return allowed;
    }

    private static Map<String, String> parseAndValidateQueryParams(
            HttpServletRequest request,
            Set<String> allowedParams
    ) {
        Map<String, String> result = new HashMap<>();
        String rawQuery = request.getQueryString();
        if (rawQuery != null && !rawQuery.isEmpty()) {
            String[] pairs = rawQuery.split("&", -1);
            for (String pair : pairs) {
                if (pair.isEmpty()) {
                    throw CommentErrorCode.INVALID_ARGUMENT.toException();
                }
                int eq = pair.indexOf('=');
                String rawKey = eq >= 0 ? pair.substring(0, eq) : pair;
                String rawVal = eq >= 0 ? pair.substring(eq + 1) : "";
                String key = decodeUrlComponent(rawKey);
                String val = decodeUrlComponent(rawVal);
                if (!allowedParams.contains(key)) {
                    throw CommentErrorCode.INVALID_ARGUMENT.toException();
                }
                if (result.containsKey(key)) {
                    throw CommentErrorCode.INVALID_ARGUMENT.toException();
                }
                result.put(key, val);
            }
        }

        // 同时核查 Servlet 参数表（兼容测试或表单透传参数）
        Map<String, String[]> paramMap = request.getParameterMap();
        if (paramMap != null && !paramMap.isEmpty()) {
            for (Map.Entry<String, String[]> entry : paramMap.entrySet()) {
                String key = entry.getKey();
                String[] values = entry.getValue();
                if (!allowedParams.contains(key)) {
                    throw CommentErrorCode.INVALID_ARGUMENT.toException();
                }
                if (values != null && values.length > 1) {
                    throw CommentErrorCode.INVALID_ARGUMENT.toException();
                }
                if (!result.containsKey(key)) {
                    result.put(key, (values != null && values.length == 1 && values[0] != null) ? values[0] : "");
                }
            }
        }
        return result;
    }

    private static String decodeUrlComponent(String raw) {
        try {
            return URLDecoder.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
    }

    private static String resolveSceneFromQuery(Map<String, String> queryParams) {
        if (!queryParams.containsKey("scene")) {
            return CommentConstants.SCENE_DISCOVER;
        }
        String raw = queryParams.get("scene");
        if (raw == null || raw.isEmpty()) {
            throw CommentErrorCode.INVALID_SCENE.toException();
        }
        if (CommentConstants.SCENE_DISCOVER.equals(raw) || CommentConstants.SCENE_FEATURED.equals(raw)) {
            return raw;
        }
        throw CommentErrorCode.INVALID_SCENE.toException();
    }

    private static CommentOperationType resolveEffectiveOperation(CommentOperationType declared, String scene) {
        if (declared == CommentOperationType.CREATE) {
            return CommentOperationType.forCreate(scene);
        }
        if (declared == CommentOperationType.ADMIN_ACTION) {
            return CommentOperationType.forAdminAction(
                    CommentScene.isFeatured(scene) ? CommentScene.FEATURED : CommentScene.DISCOVER);
        }
        return declared;
    }

    private String resolveServiceNameHeader() {
        String configured = identityManager != null ? identityManager.getServiceNameHeader() : null;
        return (configured != null && !configured.isBlank()) ? configured : AuthContext.HEADER_SERVICE_NAME;
    }

    private String resolveServiceTokenHeader() {
        String configured = identityManager != null ? identityManager.getServiceTokenHeader() : null;
        return (configured != null && !configured.isBlank()) ? configured : AuthContext.HEADER_SERVICE_TOKEN;
    }

    private static boolean hasHeader(HttpServletRequest request, String name) {
        Enumeration<String> headers = request.getHeaders(name);
        return headers != null && headers.hasMoreElements();
    }

    private static String singleHeaderValue(HttpServletRequest request, String name) {
        Enumeration<String> headers = request.getHeaders(name);
        if (headers == null || !headers.hasMoreElements()) {
            return "";
        }
        String first = headers.nextElement();
        if (headers.hasMoreElements()) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        return first != null ? first.trim() : "";
    }

    private static long parseHeaderSpaceId(HttpServletRequest request) {
        if (!hasHeader(request, AuthContext.HEADER_X_SPACE_ID)) {
            return 0L;
        }
        String raw = singleHeaderValue(request, AuthContext.HEADER_X_SPACE_ID);
        if (raw.isEmpty()) {
            throw CommentErrorCode.UNAUTHENTICATED.toException();
        }
        try {
            long parsed = Long.parseLong(raw);
            if (parsed <= 0L) {
                throw CommentErrorCode.UNAUTHENTICATED.toException();
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw CommentErrorCode.UNAUTHENTICATED.toException();
        }
    }

    private static String extractRequestId(HttpServletRequest request) {
        String raw = request.getHeader(AuthContext.HEADER_X_REQUEST_ID);
        return (raw != null && !raw.isBlank()) ? raw.trim() : null;
    }

    private static UserContext toUserContext(CommentActor actor, String authorization, boolean admin) {
        String role = admin ? "admin" : (actor.getRole() >= CommentConstants.ROLE_LEVEL_CREATOR_OR_ADMIN ? "creator" : "user");
        return UserContext.builder()
                .userId(actor.getId())
                .spaceId(actor.getSpaceId() > 0L ? actor.getSpaceId() : null)
                .role(role)
                .username(actor.getName())
                .token(stripBearerPrefix(authorization))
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
}
