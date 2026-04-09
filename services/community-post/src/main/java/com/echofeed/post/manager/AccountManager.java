package com.echofeed.post.manager;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.BatchSpacesRequest;
import com.echofeed.api.account.dto.BatchSpacesResponse;
import com.echofeed.api.account.dto.BatchUserSpacesResponse;
import com.echofeed.api.account.dto.BatchUsersRequest;
import com.echofeed.api.account.dto.BatchUsersResponse;
import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.api.account.dto.UserSpacesResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import io.github.kuebyte.base.security.jwt.JwtClaims;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.security.jwt.JwtValidationException;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.enums.PostErrorCode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户中心统一集成防腐层（Manager 层）：
 * <ul>
 *     <li>统一收口原 4 套平行 account-service 包装（鉴权、空间/用户资料补全、积分空间目录分页、评论身份核验）；</li>
 *     <li>底层全部经由 {@link AccountFeignClient}（OpenFeign）+ {@link JwtTokenVerifier} + {@link InternalTokenValidator} 实现；</li>
 *     <li>严格保持跨空间验签契约（{@code primary_space_id > 0} 优先，绝不因 {@code X-Space-Id != primary_space_id} 返回 403，
 *     account-service 5xx 时本地 JWT 降级，兼容 {@code "gateway" -> "community-gateway"} 别名）。</li>
 * </ul>
 */
@Slf4j
@Component
public class AccountManager {

    private static final int BATCH_CHUNK_SIZE = 200;
    private static final int SPACE_PAGE_SIZE = 100;
    private static final int MAX_SPACE_PAGES = 200;

    private final ObjectProvider<AccountFeignClient> feignClientProvider;
    private final AccountFeignClient directFeignClient;
    private final JwtTokenVerifier jwtTokenVerifier;
    private final InternalTokenValidator internalTokenValidator;
    private final CommunityPostProperties properties;
    private final Cache<Long, String> spaceNameCache;

    @Autowired
    public AccountManager(
            ObjectProvider<AccountFeignClient> feignClientProvider,
            ObjectProvider<JwtTokenVerifier> jwtTokenVerifierProvider,
            ObjectProvider<InternalTokenValidator> internalTokenValidatorProvider,
            CommunityPostProperties properties
    ) {
        // 延迟持有 AccountFeignClient Provider，避免在 WebMvcConfigurer 装配拦截器阶段提前触发 Feign/Jackson 初始化
        this.feignClientProvider = feignClientProvider;
        this.directFeignClient = null;
        this.jwtTokenVerifier = jwtTokenVerifierProvider != null ? jwtTokenVerifierProvider.getIfAvailable() : null;
        this.internalTokenValidator = internalTokenValidatorProvider != null ? internalTokenValidatorProvider.getIfAvailable() : null;
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.spaceNameCache = Caffeine.newBuilder()
                .maximumSize(2_000)
                .expireAfterWrite(Duration.ofSeconds(60))
                .build();
    }

    /**
     * 供单元测试直接构造。
     */
    public AccountManager(
            AccountFeignClient accountFeignClient,
            JwtTokenVerifier jwtTokenVerifier,
            InternalTokenValidator internalTokenValidator,
            CommunityPostProperties properties
    ) {
        this.feignClientProvider = null;
        this.directFeignClient = accountFeignClient;
        this.jwtTokenVerifier = jwtTokenVerifier;
        this.internalTokenValidator = internalTokenValidator;
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.spaceNameCache = Caffeine.newBuilder()
                .maximumSize(2_000)
                .expireAfterWrite(Duration.ofSeconds(60))
                .build();
    }

    private AccountFeignClient resolveFeignClient() {
        if (directFeignClient != null) {
            return directFeignClient;
        }
        return feignClientProvider != null ? feignClientProvider.getIfAvailable() : null;
    }

    /**
     * 实时验签后的完整用户身份快照（除 {@link UserContext} 字段外，额外保留昵称与头像供投稿线索和评论模块使用）。
     */
    public record VerifiedUser(
            long userId,
            String username,
            String role,
            long spaceId,
            String nickname,
            String avatarUrl,
            boolean authenticated
    ) {
        public boolean isAdmin() {
            return PostConstants.ROLE_ADMIN.equalsIgnoreCase(role);
        }

        public UserContext toUserContext(String rawAuthorization) {
            return UserContext.builder()
                    .userId(userId)
                    .spaceId(spaceId > 0L ? spaceId : null)
                    .role(role)
                    .username(username)
                    .token(stripBearerPrefix(rawAuthorization))
                    .authenticated(authenticated)
                    .build();
        }
    }

    // ==================== JWT / 管理员 / 实时验签 ====================

    /**
     * 使用本地 HS256 JWT 验签普通登录用户；缺失或无效时抛出 401（业务码 101）。
     */
    public UserContext requireLocalUser(String authHeader, long headerSpaceId) {
        if (authHeader == null || authHeader.isBlank()) {
            throw new BusinessException(PostErrorCode.UN_LOGIN, "未提供认证令牌");
        }
        JwtClaims claims = verifyLocalJwt(authHeader);
        return UserContext.fromClaims(claims, authHeader, headerSpaceId > 0L ? headerSpaceId : null);
    }

    /**
     * 校验管理员 JWT（本地验签且 {@code role == "admin"}）；未登录抛 401（101），非管理员抛 403（102）。
     */
    public UserContext requireAdmin(String authHeader, long headerSpaceId) {
        UserContext user = requireLocalUser(authHeader, headerSpaceId);
        if (!PostConstants.ROLE_ADMIN.equalsIgnoreCase(user.getRole())) {
            throw new BusinessException(PostErrorCode.UNAUTHORIZED, "需要管理员权限");
        }
        return user;
    }

    /**
     * 通过 account-service 实时验签用户令牌，并保留跨空间语义：
     * 优先使用 account-service 返回的 {@code primary_space_id}，仅当 {@code primary_space_id <= 0} 时回退 {@code headerSpaceId}，
     * 绝不因 {@code X-Space-Id != primary_space_id} 返回 403；account-service 5xx 或不可达时自动降级为本地 JWT 验签。
     */
    public VerifiedUser requireVerifiedUser(String authHeader, long headerSpaceId) {
        if (authHeader == null || authHeader.isBlank()) {
            throw new BusinessException(PostErrorCode.UN_LOGIN, "未登录");
        }
        long safeSpaceId = Math.max(headerSpaceId, 0L);
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient != null) {
            try {
                ApiResponse<VerifyTokenResultDTO> resp = feignClient.verifyToken(authHeader);
                VerifyTokenResultDTO data = (resp != null && resp.isSuccess()) ? resp.getData() : null;
                if (data == null || data.getUserId() == null || data.getUserId() <= 0L) {
                    throw new BusinessException(PostErrorCode.UN_LOGIN, "登录状态已失效");
                }
                long resolvedSpaceId = (data.getPrimarySpaceId() != null && data.getPrimarySpaceId() > 0L)
                        ? data.getPrimarySpaceId()
                        : safeSpaceId;
                return new VerifiedUser(
                        data.getUserId(),
                        nonNull(data.getUsername()),
                        nonNull(data.getRole()),
                        resolvedSpaceId,
                        nonNull(data.getNickname()),
                        nonNull(data.getAvatarUrl()),
                        true
                );
            } catch (FeignDownstreamException ex) {
                if (ex.getDownstreamStatus() == 401 || ex.getDownstreamStatus() == 403) {
                    throw new BusinessException(PostErrorCode.UN_LOGIN, "登录状态无效或已过期");
                }
                log.warn("account-service verifyToken 临时不可用（status={}），降级为本地 JWT 验签: {}",
                        ex.getDownstreamStatus(), ex.getMessage());
            } catch (BusinessException ex) {
                throw ex;
            } catch (Exception ex) {
                log.warn("account-service verifyToken 异常，降级为本地 JWT 验签: {}", ex.getMessage());
            }
        }
        JwtClaims claims = verifyLocalJwt(authHeader);
        return new VerifiedUser(
                claims.userId(),
                nonNull(claims.username()),
                nonNull(claims.role()),
                safeSpaceId,
                nonNull(claims.username()),
                "",
                true
        );
    }

    /**
     * 可选解析当前登录用户（供公开接口判断匿名帖 {@code isSelf} 等场景）：
     * 仅信任经过本地 JWT 或 account-service 真实核验的身份，缺失或无效时返回 {@code null}。
     */
    public UserContext parseOptionalUser(String authHeader, long headerSpaceId) {
        if (authHeader == null || authHeader.isBlank()) {
            return null;
        }
        long safeSpaceId = Math.max(headerSpaceId, 0L);
        if (jwtTokenVerifier != null) {
            try {
                JwtClaims claims = jwtTokenVerifier.verifyAccessToken(authHeader);
                return UserContext.fromClaims(claims, authHeader, safeSpaceId > 0L ? safeSpaceId : null);
            } catch (JwtValidationException ignored) {
                // 本地密钥未命中时继续尝试 account-service 实时验签
            }
        }
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient != null) {
            try {
                ApiResponse<VerifyTokenResultDTO> resp = feignClient.verifyToken(authHeader);
                VerifyTokenResultDTO data = (resp != null && resp.isSuccess()) ? resp.getData() : null;
                if (data != null && data.getUserId() != null && data.getUserId() > 0L) {
                    long resolvedSpaceId = (data.getPrimarySpaceId() != null && data.getPrimarySpaceId() > 0L)
                            ? data.getPrimarySpaceId()
                            : safeSpaceId;
                    return UserContext.builder()
                            .userId(data.getUserId())
                            .spaceId(resolvedSpaceId > 0L ? resolvedSpaceId : null)
                            .role(nonNull(data.getRole()))
                            .username(nonNull(data.getUsername()))
                            .token(stripBearerPrefix(authHeader))
                            .authenticated(true)
                            .build();
                }
            } catch (Exception ex) {
                log.warn("可选用户验签调用 account-service 失败（降级为匿名视图）: {}", ex.getMessage());
            }
        }
        return null;
    }

    /**
     * 直接透传调用 account-service 实时验签接口（不吞异常，供评论身份核验精确区分 401/403/5xx）。
     */
    public VerifyTokenResultDTO verifyTokenStrict(String authHeader) {
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null) {
            throw new IllegalStateException("account-service Feign 客户端未初始化");
        }
        ApiResponse<VerifyTokenResultDTO> resp = feignClient.verifyToken(authHeader);
        if (resp == null || !resp.isSuccess()) {
            return null;
        }
        return resp.getData();
    }

    /**
     * 直接执行本地 JWT 验签并返回 {@link JwtClaims}（供评论管理员/降级路径复用）。
     */
    public JwtClaims verifyLocalJwtClaims(String authHeader) {
        return verifyLocalJwt(authHeader);
    }

    /**
     * 判断当前环境是否已装配 OpenFeign 用户中心客户端。
     */
    public boolean hasRemoteClient() {
        return resolveFeignClient() != null;
    }

    /**
     * 判断当前环境是否已装配本地 JWT 验签器。
     */
    public boolean hasLocalJwtVerifier() {
        return jwtTokenVerifier != null;
    }

    // ==================== 内部服务间凭证校验 ====================

    /**
     * 校验单一共享内部令牌（{@code X-Internal-Token}）。
     */
    public boolean isValidInternalToken(String internalToken) {
        if (internalToken == null || internalToken.isBlank()) {
            return false;
        }
        return internalTokenValidator != null && internalTokenValidator.isValidToken(internalToken);
    }

    /**
     * 获取当前配置的多服务调用方服务名请求头名称（默认 {@code X-Service-Name}，支持 {@code base.security.service-name-header} 覆盖）。
     */
    public String getServiceNameHeader() {
        return internalTokenValidator != null
                ? internalTokenValidator.getServiceNameHeader()
                : SecurityHeaders.HEADER_SERVICE_NAME;
    }

    /**
     * 获取当前配置的多服务调用方服务令牌请求头名称（默认 {@code X-Service-Token}，支持 {@code base.security.service-token-header} 覆盖）。
     */
    public String getServiceTokenHeader() {
        return internalTokenValidator != null
                ? internalTokenValidator.getServiceTokenHeader()
                : SecurityHeaders.HEADER_SERVICE_TOKEN;
    }

    /**
     * 校验多服务凭证（默认 {@code X-Service-Name} + {@code X-Service-Token}，支持自定义头名），
     * 优先匹配 {@code base.security.service-credentials}，并兼容过渡期 {@code echofeed.post.comments.auth.service-credentials}
     * 与历史服务别名 {@code "gateway" -> "community-gateway"}。
     */
    public boolean isValidServiceCredential(String serviceName, String serviceToken) {
        if (serviceName == null || serviceName.isBlank() || serviceToken == null || serviceToken.isBlank()) {
            return false;
        }
        String normalized = normalizeServiceName(serviceName);
        if (internalTokenValidator != null
                && (internalTokenValidator.isValidServiceCredential(serviceName, serviceToken)
                || (!normalized.equals(serviceName.trim())
                && internalTokenValidator.isValidServiceCredential(normalized, serviceToken)))) {
            return true;
        }
        Map<String, String> legacyCredentials = properties.getComments().getAuth().getServiceCredentials();
        if (legacyCredentials == null || legacyCredentials.isEmpty()) {
            return false;
        }
        String expected = legacyCredentials.get(normalized);
        return expected != null && !expected.isBlank()
                && InternalTokenValidator.constantTimeEquals(expected.trim(), serviceToken.trim());
    }

    /**
     * 强校验内部服务调用（支持 {@code X-Internal-Token} 或 {@code X-Service-Name/Token} 任一有效凭证）：
     * 缺失凭证抛 401（101），凭证不匹配抛 403（102）。
     */
    public String requireInternalService(String internalToken, String serviceName, String serviceToken) {
        boolean hasShared = internalToken != null && !internalToken.isBlank();
        boolean hasPair = (serviceName != null && !serviceName.isBlank())
                || (serviceToken != null && !serviceToken.isBlank());
        if (!hasShared && !hasPair) {
            throw new BusinessException(PostErrorCode.UN_LOGIN, "缺少内部服务认证请求头");
        }
        if (hasShared && isValidInternalToken(internalToken)) {
            return "internal";
        }
        if (serviceName != null && !serviceName.isBlank() && serviceToken != null && !serviceToken.isBlank()) {
            if (isValidServiceCredential(serviceName, serviceToken)) {
                return normalizeServiceName(serviceName);
            }
            throw new BusinessException(PostErrorCode.UNAUTHORIZED, "内部服务凭证无效");
        }
        if (hasShared) {
            throw new BusinessException(PostErrorCode.UNAUTHORIZED, "内部服务令牌无效");
        }
        throw new BusinessException(PostErrorCode.UN_LOGIN, "缺少内部服务认证请求头");
    }

    /**
     * 判断请求是否携带任一合法内部服务凭证（用于网关透传用户 ID 信任校验）。
     */
    public boolean isValidInternalCaller(String internalToken, String serviceName, String serviceToken) {
        return isValidInternalToken(internalToken) || isValidServiceCredential(serviceName, serviceToken);
    }

    public static String normalizeServiceName(String rawName) {
        if (rawName == null) {
            return "";
        }
        String trimmed = rawName.trim();
        if ("gateway".equalsIgnoreCase(trimmed)) {
            return "community-gateway";
        }
        return trimmed;
    }

    // ==================== 用户与空间查询（含 Caffeine 空间名缓存与分批保护） ====================

    /**
     * 查询单个用户资料（fail-open，失败或不存在时返回 {@code null}）。
     */
    public UserInfoDTO getUser(long userId) {
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null || userId <= 0L) {
            return null;
        }
        try {
            ApiResponse<UserInfoDTO> resp = feignClient.getUserById(userId);
            return (resp != null && resp.isSuccess()) ? resp.getData() : null;
        } catch (Exception ex) {
            log.warn("查询单个用户资料失败 userId={}: {}", userId, ex.getMessage());
            return null;
        }
    }

    /**
     * 严格查询单个用户资料（透传下游异常，供评论身份核验映射错误码）。
     */
    public UserInfoDTO getUserStrict(long userId) {
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null || userId <= 0L) {
            return null;
        }
        ApiResponse<UserInfoDTO> resp = feignClient.getUserById(userId);
        return (resp != null && resp.isSuccess()) ? resp.getData() : null;
    }

    /**
     * 批量查询用户资料映射（自动按 200 条分片，fail-open）。
     */
    public Map<Long, UserInfoDTO> batchGetUsers(Collection<Long> userIds) {
        List<Long> validIds = deduplicatePositiveIds(userIds);
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null || validIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, UserInfoDTO> result = new LinkedHashMap<>(validIds.size());
        for (int i = 0; i < validIds.size(); i += BATCH_CHUNK_SIZE) {
            List<Long> chunk = validIds.subList(i, Math.min(i + BATCH_CHUNK_SIZE, validIds.size()));
            try {
                ApiResponse<BatchUsersResponse> resp = feignClient.batchGetUsers(
                        BatchUsersRequest.builder().userIds(chunk).build());
                BatchUsersResponse body = (resp != null && resp.isSuccess()) ? resp.getData() : null;
                if (body != null && body.getUsers() != null) {
                    for (UserInfoDTO user : body.getUsers()) {
                        if (user != null && user.getUserId() != null && user.getUserId() > 0L) {
                            result.put(user.getUserId(), user);
                        }
                    }
                }
            } catch (Exception ex) {
                log.warn("批量查询 account-service 用户信息失败（已降级跳过该分片）: {}", ex.getMessage());
            }
        }
        return result;
    }

    /**
     * 查询单个用户已加入的空间成员列表（fail-open）。
     */
    public List<UserSpaceMembershipDTO> getUserSpaces(long userId) {
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null || userId <= 0L) {
            return Collections.emptyList();
        }
        try {
            ApiResponse<UserSpacesResponse> resp = feignClient.getUserSpaces(userId);
            UserSpacesResponse body = (resp != null && resp.isSuccess()) ? resp.getData() : null;
            return (body != null && body.getSpaces() != null) ? body.getSpaces() : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("查询用户空间列表失败 userId={}: {}", userId, ex.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 严格查询单个用户已加入的空间成员列表（透传下游异常，供评论空间角色鉴权使用）。
     */
    public List<UserSpaceMembershipDTO> getUserSpacesStrict(long userId) {
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null || userId <= 0L) {
            return Collections.emptyList();
        }
        ApiResponse<UserSpacesResponse> resp = feignClient.getUserSpaces(userId);
        UserSpacesResponse body = (resp != null && resp.isSuccess()) ? resp.getData() : null;
        return (body != null && body.getSpaces() != null) ? body.getSpaces() : Collections.emptyList();
    }

    /**
     * 批量查询多用户所属空间映射（自动按 200 条分片，fail-open）。
     */
    public Map<Long, List<UserSpaceMembershipDTO>> batchGetUserSpaces(Collection<Long> userIds) {
        List<Long> validIds = deduplicatePositiveIds(userIds);
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null || validIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, List<UserSpaceMembershipDTO>> result = new LinkedHashMap<>(validIds.size());
        for (int i = 0; i < validIds.size(); i += BATCH_CHUNK_SIZE) {
            List<Long> chunk = validIds.subList(i, Math.min(i + BATCH_CHUNK_SIZE, validIds.size()));
            try {
                ApiResponse<BatchUserSpacesResponse> resp = feignClient.batchGetUserSpaces(
                        BatchUsersRequest.builder().userIds(chunk).build());
                BatchUserSpacesResponse body = (resp != null && resp.isSuccess()) ? resp.getData() : null;
                if (body != null && body.getUserSpaces() != null) {
                    body.getUserSpaces().forEach((rawUid, spaces) -> {
                        try {
                            long uid = Long.parseLong(rawUid);
                            if (uid > 0L) {
                                result.put(uid, spaces != null ? spaces : Collections.emptyList());
                            }
                        } catch (NumberFormatException ignored) {
                            log.warn("忽略非法 user_spaces 键: {}", rawUid);
                        }
                    });
                }
            } catch (Exception ex) {
                log.warn("批量查询用户空间列表失败（已降级跳过该分片）: {}", ex.getMessage());
            }
        }
        return result;
    }

    /**
     * 查询单个空间详情（fail-open，同时刷新空间名短缓存）。
     */
    public SpaceInfoDTO getSpace(long spaceId) {
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null || spaceId <= 0L) {
            return null;
        }
        try {
            ApiResponse<SpaceInfoDTO> resp = feignClient.getSpaceById(spaceId);
            SpaceInfoDTO info = (resp != null && resp.isSuccess()) ? resp.getData() : null;
            if (info != null && info.getName() != null) {
                spaceNameCache.put(spaceId, info.getName().trim());
            }
            return info;
        } catch (Exception ex) {
            log.warn("查询单个空间失败 spaceId={}: {}", spaceId, ex.getMessage());
            return null;
        }
    }

    /**
     * 批量查询空间详情映射（自动按 200 条分片，fail-open）。
     */
    public Map<Long, SpaceInfoDTO> batchGetSpaces(Collection<Long> spaceIds) {
        List<Long> validIds = deduplicatePositiveIds(spaceIds);
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null || validIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, SpaceInfoDTO> result = new LinkedHashMap<>(validIds.size());
        for (int i = 0; i < validIds.size(); i += BATCH_CHUNK_SIZE) {
            List<Long> chunk = validIds.subList(i, Math.min(i + BATCH_CHUNK_SIZE, validIds.size()));
            try {
                ApiResponse<BatchSpacesResponse> resp = feignClient.batchGetSpaces(
                        BatchSpacesRequest.builder().spaceIds(chunk).build());
                BatchSpacesResponse body = (resp != null && resp.isSuccess()) ? resp.getData() : null;
                if (body != null && body.getSpaces() != null) {
                    for (SpaceInfoDTO space : body.getSpaces()) {
                        if (space != null && space.getSpaceId() != null && space.getSpaceId() > 0L) {
                            result.put(space.getSpaceId(), space);
                            if (space.getName() != null) {
                                spaceNameCache.put(space.getSpaceId(), space.getName().trim());
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                log.warn("批量查询 account-service 空间信息失败（已降级跳过该分片）: {}", ex.getMessage());
            }
        }
        return result;
    }

    /**
     * 查询单个空间名称（优先命中 60s 本地 Caffeine 缓存）。
     */
    public String getSpaceName(long spaceId) {
        if (spaceId <= 0L) {
            return "";
        }
        String cached = spaceNameCache.getIfPresent(spaceId);
        if (cached != null) {
            return cached;
        }
        SpaceInfoDTO info = getSpace(spaceId);
        return (info != null && info.getName() != null) ? info.getName().trim() : "";
    }

    /**
     * 批量查询空间名称映射（优先命中本地 Caffeine 缓存，仅对未命中空间发起批量 RPC）。
     */
    public Map<Long, String> batchGetSpaceNames(Collection<Long> spaceIds) {
        List<Long> validIds = deduplicatePositiveIds(spaceIds);
        if (validIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, String> names = new LinkedHashMap<>(validIds.size());
        List<Long> missing = new ArrayList<>();
        for (Long id : validIds) {
            String cached = spaceNameCache.getIfPresent(id);
            if (cached != null) {
                names.put(id, cached);
            } else {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            Map<Long, SpaceInfoDTO> fetched = batchGetSpaces(missing);
            fetched.forEach((id, info) -> {
                if (info != null && info.getName() != null) {
                    names.put(id, info.getName().trim());
                }
            });
        }
        return names;
    }

    /**
     * 分页拉取全部有效空间目录（fail-closed，带最大页数上限保护，防止上游 total 异常导致死循环）。
     */
    public List<SpaceInfoDTO> listAllValidSpaces() {
        AccountFeignClient feignClient = resolveFeignClient();
        if (feignClient == null) {
            throw new IllegalStateException("account: 空间目录 Feign 客户端未初始化");
        }
        List<SpaceInfoDTO> spaces = new ArrayList<>();
        Set<Long> seen = new HashSet<>();

        for (int page = 1; page <= MAX_SPACE_PAGES; page++) {
            ApiResponse<SpacePageResponse> resp = feignClient.listSpaces(page, SPACE_PAGE_SIZE, null, null);
            if (resp == null || !resp.isSuccess()) {
                int code = resp != null ? resp.getCode() : -1;
                throw new IllegalStateException("account: 空间目录接口返回错误码 code=" + code);
            }
            SpacePageResponse payload = resp.getData();
            if (payload == null) {
                throw new IllegalStateException("account: 空间目录响应缺少 data 字段");
            }
            int before = spaces.size();
            if (payload.getItems() != null) {
                for (SpaceInfoDTO item : payload.getItems()) {
                    if (item == null || item.getSpaceId() == null || item.getSpaceId() <= 0L) {
                        throw new IllegalStateException("account: 空间目录包含无效的 space_id");
                    }
                    if (seen.add(item.getSpaceId())) {
                        SpaceInfoDTO normalized = SpaceInfoDTO.builder()
                                .spaceId(item.getSpaceId())
                                .name(item.getName() != null ? item.getName().trim() : "")
                                .slug(item.getSlug() != null ? item.getSlug().trim() : "")
                                .description(item.getDescription())
                                .avatarUrl(item.getAvatarUrl())
                                .visibility(item.getVisibility())
                                .status(item.getStatus())
                                .createdAt(item.getCreatedAt())
                                .updatedAt(item.getUpdatedAt())
                                .build();
                        spaces.add(normalized);
                    }
                }
            }
            if (spaces.size() >= payload.getTotal()) {
                return spaces;
            }
            if (spaces.size() == before) {
                throw new IllegalStateException("account: 空间目录分页结果不完整");
            }
        }
        throw new IllegalStateException("account: 空间目录分页超出最大页数上限 (" + MAX_SPACE_PAGES + ")");
    }

    private JwtClaims verifyLocalJwt(String authHeader) {
        if (jwtTokenVerifier == null) {
            throw new BusinessException(PostErrorCode.UN_LOGIN, "服务端未配置 JWT 验签器");
        }
        try {
            return jwtTokenVerifier.verifyAccessToken(authHeader);
        } catch (JwtValidationException ex) {
            throw new BusinessException(PostErrorCode.UN_LOGIN, ex.getMessage());
        }
    }

    private static List<Long> deduplicatePositiveIds(Collection<Long> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> set = new LinkedHashSet<>(rawIds.size());
        for (Long id : rawIds) {
            if (id != null && id > 0L) {
                set.add(id);
            }
        }
        return new ArrayList<>(set);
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

    private static String nonNull(String s) {
        return s != null ? s : "";
    }
}
