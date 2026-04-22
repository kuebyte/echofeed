package com.echofeed.post.comment.manager;

import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import io.github.kuebyte.base.security.jwt.JwtClaims;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.util.CommentContentRules;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.manager.AccountManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 评论身份核验与资料补全管理器（Manager 层）：
 * <ul>
 *     <li>统一复用 {@link AccountManager}，绝不触碰 {@code HttpServletRequest}；</li>
 *     <li>严格保留跨空间验签语义：{@code primary_space_id > 0} 优先，绝不因 {@code X-Space-Id != primary_space_id} 返回 403，
 *         仅在 {@code primary_space_id <= 0} 时回退请求头 {@code X-Space-Id}，account-service 5xx 自动降级本地 JWT；</li>
 *     <li>用户资料与空间归属并发拉取统一托管于 Spring 虚拟线程 {@link AsyncTaskExecutor} 并强制 {@code orTimeout} 收敛。</li>
 * </ul>
 */
@Slf4j
@Component
public class CommentIdentityManager {

    private static final long DEFAULT_AUTH_TIMEOUT_MS = 1_000L;

    private final AccountManager accountManager;
    private final CommunityPostProperties properties;
    private final AsyncTaskExecutor taskExecutor;

    @Autowired
    public CommentIdentityManager(
            AccountManager accountManager,
            CommunityPostProperties properties,
            @Qualifier("commentVirtualTaskExecutor") AsyncTaskExecutor taskExecutor
    ) {
        this.accountManager = accountManager;
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.taskExecutor = taskExecutor != null ? taskExecutor : createFallbackExecutor();
    }

    /**
     * 供单元测试直接构造（使用默认配置与内置轻量虚拟线程执行器）。
     */
    public CommentIdentityManager(AccountManager accountManager) {
        this(accountManager, new CommunityPostProperties(), null);
    }

    /**
     * 获取当前配置的多服务调用方服务名请求头名称（默认 {@code X-Service-Name}）。
     */
    public String getServiceNameHeader() {
        return accountManager != null
                ? accountManager.getServiceNameHeader()
                : SecurityHeaders.HEADER_SERVICE_NAME;
    }

    /**
     * 获取当前配置的多服务调用方服务令牌请求头名称（默认 {@code X-Service-Token}）。
     */
    public String getServiceTokenHeader() {
        return accountManager != null
                ? accountManager.getServiceTokenHeader()
                : SecurityHeaders.HEADER_SERVICE_TOKEN;
    }

    /**
     * 校验内部服务间调用凭据（支持 {@code "gateway" -> "community-gateway"} 别名与过渡期兼容凭据）。
     */
    public void authenticateService(String serviceName, String serviceToken) {
        if (accountManager == null || !accountManager.isValidServiceCredential(serviceName, serviceToken)) {
            throw CommentErrorCode.UNAUTHENTICATED.toException();
        }
    }

    /**
     * 执行用户令牌实时验签，严格遵守跨空间与降级语义。
     */
    public VerifiedIdentity verifyUser(String authorization, int requiredRoleLevel, long headerSpaceId) {
        if (authorization == null || authorization.isBlank()) {
            throw CommentErrorCode.UNAUTHENTICATED.toException();
        }
        if (accountManager == null) {
            throw CommentErrorCode.IDENTITY_UNAVAILABLE.toException();
        }
        long safeHeaderSpaceId = Math.max(headerSpaceId, 0L);

        if (accountManager.hasRemoteClient()) {
            try {
                VerifyTokenResultDTO result = accountManager.verifyTokenStrict(authorization);
                if (result == null || result.getUserId() == null || result.getUserId() <= 0L) {
                    throw CommentErrorCode.UNAUTHENTICATED.toException();
                }
                int roleLevel = roleToPolicyLevel(result.getRole());
                if (requiredRoleLevel > CommentConstants.ROLE_LEVEL_ANY && roleLevel < requiredRoleLevel) {
                    throw CommentErrorCode.PERMISSION_DENIED.toException();
                }
                // 冻结跨空间契约：primary_space_id > 0 优先，绝不因 X-Space-Id != primary_space_id 拒返 403
                long resolvedSpaceId = (result.getPrimarySpaceId() != null && result.getPrimarySpaceId() > 0L)
                        ? result.getPrimarySpaceId()
                        : safeHeaderSpaceId;
                String displayName = firstNonBlank(result.getNickname(), result.getUsername());
                String avatarUrl = result.getAvatarUrl() != null ? result.getAvatarUrl().trim() : "";
                return new VerifiedIdentity(result.getUserId(), resolvedSpaceId, roleLevel, displayName, avatarUrl);
            } catch (FeignDownstreamException ex) {
                int downstreamStatus = ex.getDownstreamStatus();
                if (downstreamStatus == 401) {
                    throw CommentErrorCode.UNAUTHENTICATED.toException(ex);
                }
                if (downstreamStatus == 403) {
                    throw CommentErrorCode.PERMISSION_DENIED.toException(ex);
                }
                if (!accountManager.hasLocalJwtVerifier()) {
                    throw CommentErrorCode.IDENTITY_UNAVAILABLE.toException(ex);
                }
                log.warn("评论实时验签调用 account-service 失败（status={}），降级本地 JWT 验签: {}",
                        downstreamStatus, ex.getMessage());
            } catch (BusinessException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                if (!accountManager.hasLocalJwtVerifier()) {
                    throw CommentErrorCode.IDENTITY_UNAVAILABLE.toException(ex);
                }
                log.warn("评论实时验签调用 account-service 异常，降级本地 JWT 验签: {}", ex.getMessage());
            }
        }

        return verifyUserLocally(authorization, requiredRoleLevel, safeHeaderSpaceId);
    }

    /**
     * C 端评论/提醒接口认证：校验内部服务凭据 + 用户实时验签 + 场景角色策略准入。
     */
    public CommentActor authenticateUser(
            String serviceName,
            String serviceToken,
            String authorization,
            long headerSpaceId,
            String scene
    ) {
        authenticateService(serviceName, serviceToken);
        VerifiedIdentity identity = verifyUser(authorization, CommentConstants.ROLE_LEVEL_ANY, headerSpaceId);
        CommentContentRules.resolveAudienceForScene(scene, identity.roleLevel());
        return new CommentActor(
                identity.userId(),
                identity.spaceId(),
                identity.roleLevel(),
                identity.userName(),
                "",
                identity.avatarUrl(),
                false,
                false,
                false
        );
    }

    /**
     * 管理端评论接口认证：可选内部服务凭据核验 + 管理员 JWT 鉴权 + 按操作赋予精细权限位。
     */
    public CommentActor authenticateAdmin(
            String serviceName,
            String serviceToken,
            boolean serviceHeadersPresent,
            String authorization,
            long headerSpaceId,
            CommentOperationType operation
    ) {
        if (serviceHeadersPresent) {
            authenticateService(serviceName, serviceToken);
        }
        if (operation == null
                || !operation.isAdmin()
                || operation.getAdminPermission() == CommentOperationType.AdminPermission.NONE) {
            throw CommentErrorCode.PERMISSION_DENIED.toException();
        }
        if (authorization == null || authorization.isBlank()) {
            throw CommentErrorCode.UNAUTHENTICATED.toException();
        }
        if (accountManager == null) {
            throw CommentErrorCode.IDENTITY_UNAVAILABLE.toException();
        }

        UserContext adminCtx;
        try {
            adminCtx = accountManager.requireAdmin(authorization, Math.max(headerSpaceId, 0L));
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == PostErrorCode.UNAUTHORIZED || ex.getHttpStatus() == 403) {
                throw CommentErrorCode.PERMISSION_DENIED.toException(ex);
            }
            throw CommentErrorCode.UNAUTHENTICATED.toException(ex);
        }

        long spaceId = adminCtx.getSpaceId() != null && adminCtx.getSpaceId() > 0L
                ? adminCtx.getSpaceId()
                : Math.max(headerSpaceId, 0L);
        String name = adminCtx.getUsername() != null ? adminCtx.getUsername().trim() : "";

        boolean canView = true;
        boolean canPin = operation.getAdminPermission() == CommentOperationType.AdminPermission.PIN_OR_MODERATE;
        boolean canManageSetting = operation.getAdminPermission() == CommentOperationType.AdminPermission.MANAGE_SETTING;
        return new CommentActor(
                adminCtx.getUserId(),
                spaceId,
                CommentConstants.ROLE_LEVEL_CREATOR_OR_ADMIN,
                name,
                "",
                "",
                canView,
                canPin,
                canManageSetting
        );
    }

    /**
     * 并发补全发评/点赞所需的作者实名资料与所属空间名称快照（事务外执行，带严格超时控制）。
     */
    public CommentActor resolveProfile(CommentActor actor) {
        if (actor == null || actor.getId() <= 0L) {
            throw CommentErrorCode.UNAUTHENTICATED.toException();
        }
        if (accountManager == null || !accountManager.hasRemoteClient()) {
            CommentActor fallback = actor.copy();
            fallback.setName(validateCodepointLimit(fallback.getName(), CommentConstants.MAX_AUTHOR_NAME_CODEPOINTS));
            fallback.setSpaceName(validateCodepointLimit(fallback.getSpaceName(), CommentConstants.MAX_AUTHOR_SPACE_NAME_CODEPOINTS));
            fallback.setAvatarUrl(validateByteLimit(fallback.getAvatarUrl(), CommentConstants.MAX_AUTHOR_AVATAR_BYTES));
            return fallback;
        }

        long timeoutMs = resolveAuthTimeoutMs();
        long userId = actor.getId();
        CompletableFuture<UserInfoDTO> userFuture = CompletableFuture
                .supplyAsync(() -> accountManager.getUserStrict(userId), taskExecutor)
                .orTimeout(timeoutMs, TimeUnit.MILLISECONDS);
        CompletableFuture<List<UserSpaceMembershipDTO>> spacesFuture = CompletableFuture
                .supplyAsync(() -> accountManager.getUserSpacesStrict(userId), taskExecutor)
                .orTimeout(timeoutMs, TimeUnit.MILLISECONDS);

        UserInfoDTO userInfo;
        List<UserSpaceMembershipDTO> spaces;
        try {
            CompletableFuture.allOf(userFuture, spacesFuture).join();
            userInfo = userFuture.join();
            spaces = spacesFuture.join();
        } catch (CompletionException ex) {
            userFuture.cancel(true);
            spacesFuture.cancel(true);
            Throwable cause = ex.getCause();
            if (cause instanceof FeignDownstreamException fde) {
                if (fde.getDownstreamStatus() == 401) {
                    throw CommentErrorCode.UNAUTHENTICATED.toException(fde);
                }
                if (fde.getDownstreamStatus() == 403) {
                    throw CommentErrorCode.PERMISSION_DENIED.toException(fde);
                }
            }
            if (cause instanceof TimeoutException) {
                log.warn("评论补全用户资料超时 userId={}, timeoutMs={}", userId, timeoutMs);
            } else {
                log.warn("评论补全用户资料失败 userId={}: {}", userId, cause != null ? cause.getMessage() : ex.getMessage());
            }
            throw CommentErrorCode.PROFILE_UNAVAILABLE.toException(cause != null ? cause : ex);
        }

        if (userInfo == null) {
            throw CommentErrorCode.PROFILE_UNAVAILABLE.toException();
        }

        CommentActor enriched = actor.copy();
        String resolvedName = firstNonBlank(userInfo.getNickname(), userInfo.getUsername(), actor.getName());
        enriched.setName(validateCodepointLimit(resolvedName, CommentConstants.MAX_AUTHOR_NAME_CODEPOINTS));

        String resolvedAvatar = firstNonBlank(userInfo.getAvatarUrl(), actor.getAvatarUrl());
        enriched.setAvatarUrl(validateByteLimit(resolvedAvatar, CommentConstants.MAX_AUTHOR_AVATAR_BYTES));

        long targetSpaceId = actor.getSpaceId();
        String resolvedSpaceName = actor.getSpaceName() != null ? actor.getSpaceName() : "";
        if (spaces != null && !spaces.isEmpty()) {
            UserSpaceMembershipDTO matched = null;
            if (targetSpaceId > 0L) {
                for (UserSpaceMembershipDTO m : spaces) {
                    if (m != null && m.getSpaceId() != null && m.getSpaceId() == targetSpaceId) {
                        matched = m;
                        break;
                    }
                }
            }
            if (matched == null && targetSpaceId <= 0L) {
                for (UserSpaceMembershipDTO m : spaces) {
                    if (m != null && m.getSpaceId() != null && m.getSpaceId() > 0L) {
                        matched = m;
                        targetSpaceId = m.getSpaceId();
                        break;
                    }
                }
            }
            if (matched != null && matched.getName() != null && !matched.getName().isBlank()) {
                resolvedSpaceName = matched.getName().trim();
            }
        }
        enriched.setSpaceId(targetSpaceId);
        enriched.setSpaceName(validateCodepointLimit(resolvedSpaceName, CommentConstants.MAX_AUTHOR_SPACE_NAME_CODEPOINTS));
        return enriched;
    }

    /**
     * 将平台角色字符串映射为评论策略等级（user -> 1，creator/admin -> 2，其余 -> 0）。
     */
    public static int roleToPolicyLevel(String role) {
        if (role == null || role.isBlank()) {
            return CommentConstants.ROLE_LEVEL_ANY;
        }
        String normalized = role.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "user" -> CommentConstants.ROLE_LEVEL_USER;
            case "creator", "admin" -> CommentConstants.ROLE_LEVEL_CREATOR_OR_ADMIN;
            default -> CommentConstants.ROLE_LEVEL_ANY;
        };
    }

    private VerifiedIdentity verifyUserLocally(String authorization, int requiredRoleLevel, long safeHeaderSpaceId) {
        if (!accountManager.hasLocalJwtVerifier()) {
            throw CommentErrorCode.IDENTITY_UNAVAILABLE.toException();
        }
        JwtClaims claims;
        try {
            claims = accountManager.verifyLocalJwtClaims(authorization);
        } catch (BusinessException ex) {
            throw CommentErrorCode.UNAUTHENTICATED.toException(ex);
        }
        if (claims == null || claims.userId() <= 0L) {
            throw CommentErrorCode.UNAUTHENTICATED.toException();
        }
        int roleLevel = roleToPolicyLevel(claims.role());
        if (requiredRoleLevel > CommentConstants.ROLE_LEVEL_ANY && roleLevel < requiredRoleLevel) {
            throw CommentErrorCode.PERMISSION_DENIED.toException();
        }
        String name = claims.username() != null ? claims.username().trim() : "";
        return new VerifiedIdentity(claims.userId(), safeHeaderSpaceId, roleLevel, name, "");
    }

    private long resolveAuthTimeoutMs() {
        long ms = (properties.getComments() != null && properties.getComments().getAuth() != null)
                ? properties.getComments().getAuth().getTimeoutMs()
                : DEFAULT_AUTH_TIMEOUT_MS;
        return ms > 0L ? ms : DEFAULT_AUTH_TIMEOUT_MS;
    }

    private static String firstNonBlank(String... candidates) {
        if (candidates == null) {
            return "";
        }
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return "";
    }

    private static String validateCodepointLimit(String value, int maxCodepoints) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.codePointCount(0, value.length()) > maxCodepoints) {
            throw CommentErrorCode.PROFILE_UNAVAILABLE.toException();
        }
        return value;
    }

    private static String validateByteLimit(String value, int maxBytes) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
            throw CommentErrorCode.PROFILE_UNAVAILABLE.toException();
        }
        return value;
    }

    private static AsyncTaskExecutor createFallbackExecutor() {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("comment-id-vt-");
        executor.setVirtualThreads(true);
        executor.setTaskTerminationTimeout(15_000L);
        return executor;
    }

    /**
     * 实时验签输出的用户身份快照。
     */
    public record VerifiedIdentity(
            long userId,
            long spaceId,
            int roleLevel,
            String userName,
            String avatarUrl
    ) {
    }
}
