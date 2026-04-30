package com.echofeed.gateway.manager;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.api.account.dto.UserSpacesResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import io.github.kuebyte.base.security.jwt.JwtClaims;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.security.jwt.JwtValidationException;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.config.GatewayProperties;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 用户中心下游管理器（基于 OpenFeign {@link AccountFeignClient} 与 {@link JwtTokenVerifier}）：
 * <ul>
 *     <li>实时核验 Access Token 签名、黑名单与封禁态；显式 401/403 严格拒绝，网络/5xx 故障且未开启强制远端校验时自动降级本地 HS256 验签；</li>
 *     <li>通过原生 Caffeine TTL 缓存查询用户所属空间列表，供频道准入门禁白名单与豁免判定复用；</li>
 *     <li>跨空间请求仅透传调用方提供的有效 {@code X-Space-Id}，绝不拦截跨空间互动提醒等合法查询。</li>
 * </ul>
 */
@Slf4j
@Component
public class AccountManager {

    /**
     * 单个 Authorization 请求头允许的最大字符长度
     */
    public static final int MAX_TOKEN_LENGTH = 8192;

    private static final long USER_SPACE_CACHE_MAX_SIZE = 20_000L;
    private static final int DEFAULT_USER_SPACE_TTL_SECONDS = 60;

    private final AccountFeignClient accountFeignClient;
    private final JwtTokenVerifier jwtTokenVerifier;
    private final GatewayProperties gatewayProperties;
    private final GatewayDynamicConfigService dynamicConfigService;
    private final Clock clock;
    private final Cache<Long, List<Long>> userSpaceCache;

    @Autowired
    public AccountManager(
            @Lazy ObjectProvider<AccountFeignClient> accountFeignClientProvider,
            ObjectProvider<JwtTokenVerifier> jwtTokenVerifierProvider,
            GatewayProperties gatewayProperties,
            ObjectProvider<GatewayDynamicConfigService> dynamicConfigProvider,
            ObjectProvider<Clock> clockProvider
    ) {
        this(
                accountFeignClientProvider != null ? accountFeignClientProvider.getIfAvailable() : null,
                jwtTokenVerifierProvider != null ? jwtTokenVerifierProvider.getIfAvailable() : null,
                gatewayProperties,
                dynamicConfigProvider != null ? dynamicConfigProvider.getIfAvailable() : null,
                clockProvider != null ? clockProvider.getIfAvailable(() -> Clock.system(CommunityConstants.DEFAULT_ZONE))
                        : Clock.system(CommunityConstants.DEFAULT_ZONE)
        );
    }

    public AccountManager(
            AccountFeignClient accountFeignClient,
            JwtTokenVerifier jwtTokenVerifier,
            GatewayProperties gatewayProperties,
            GatewayDynamicConfigService dynamicConfigService,
            Clock clock
    ) {
        this.accountFeignClient = accountFeignClient;
        this.jwtTokenVerifier = jwtTokenVerifier;
        this.gatewayProperties = gatewayProperties != null ? gatewayProperties : new GatewayProperties();
        this.dynamicConfigService = dynamicConfigService;
        this.clock = clock != null ? clock : Clock.system(CommunityConstants.DEFAULT_ZONE);
        this.userSpaceCache = Caffeine.newBuilder()
                .maximumSize(USER_SPACE_CACHE_MAX_SIZE)
                .ticker(() -> TimeUnit.MILLISECONDS.toNanos(this.clock.millis()))
                .expireAfter(new Expiry<Long, List<Long>>() {
                    @Override
                    public long expireAfterCreate(Long key, List<Long> value, long currentTime) {
                        return resolveUserSpaceCacheTtlNanos();
                    }

                    @Override
                    public long expireAfterUpdate(Long key, List<Long> value, long currentTime, long currentDuration) {
                        return resolveUserSpaceCacheTtlNanos();
                    }

                    @Override
                    public long expireAfterRead(Long key, List<Long> value, long currentTime, long currentDuration) {
                        return currentDuration;
                    }
                })
                .build();
    }

    /**
     * 核验 Authorization Bearer Token 并构建不可变 {@link UserContext}。
     *
     * @param rawHeader   原始 Authorization 请求头或纯 JWT 文本
     * @param hintSpaceId 请求头 {@code X-Space-Id} 解析出的可选目标空间 ID（<=0 表示未指定）
     * @return 已认证的 {@link UserContext}
     */
    public UserContext verifyToken(String rawHeader, long hintSpaceId) {
        if (rawHeader == null || rawHeader.isBlank() || rawHeader.length() > MAX_TOKEN_LENGTH) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "认证 token 格式非法", "unauthorized");
        }
        String pureToken;
        try {
            pureToken = JwtTokenVerifier.extractBearerToken(rawHeader);
        } catch (JwtValidationException ex) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, ex.getMessage(), "unauthorized", ex);
        }

        boolean verifyRemote = gatewayProperties.getAuth().isVerifyRemote();
        if (accountFeignClient != null) {
            try {
                ApiResponse<VerifyTokenResultDTO> response = accountFeignClient.verifyToken(
                        SecurityHeaders.BEARER_PREFIX + pureToken);
                if (response == null) {
                    return handleRemoteFailure(verifyRemote, pureToken, hintSpaceId, "身份服务返回空响应", null);
                }
                if (!response.isSuccess()) {
                    if (response.getCode() == CommunityConstants.CODE_UNAUTHORIZED) {
                        throw new BusinessException(GatewayErrorCode.UNAUTHORIZED,
                                nonBlank(response.getMessage(), "认证失败"), "unauthorized");
                    }
                    if (response.getCode() == CommunityConstants.CODE_FORBIDDEN) {
                        throw new BusinessException(GatewayErrorCode.FORBIDDEN,
                                nonBlank(response.getMessage(), "暂无操作权限"), "forbidden");
                    }
                    return handleRemoteFailure(verifyRemote, pureToken, hintSpaceId,
                            nonBlank(response.getMessage(), "身份服务响应异常"), null);
                }
                VerifyTokenResultDTO data = response.getData();
                if (data == null || data.getUserId() == null || data.getUserId() <= 0L) {
                    throw new BusinessException(GatewayErrorCode.IDENTITY_UNAVAILABLE, "身份服务返回空身份", "identity_unavailable");
                }
                Long resolvedSpaceId = hintSpaceId > 0L
                        ? hintSpaceId
                        : (data.getPrimarySpaceId() != null && data.getPrimarySpaceId() > 0L ? data.getPrimarySpaceId() : null);
                return UserContext.builder()
                        .userId(data.getUserId())
                        .spaceId(resolvedSpaceId)
                        .role(CommunityConstants.normalizeRole(data.getRole()))
                        .username(data.getUsername() != null ? data.getUsername() : "")
                        .token(pureToken)
                        .authenticated(true)
                        .build();
            } catch (FeignDownstreamException ex) {
                if (ex.getDownstreamStatus() == CommunityConstants.CODE_UNAUTHORIZED
                        || ex.getCode() == CommunityConstants.CODE_UNAUTHORIZED) {
                    throw new BusinessException(GatewayErrorCode.UNAUTHORIZED,
                            nonBlank(ex.getMessage(), "认证失败"), "unauthorized", ex);
                }
                if (ex.getDownstreamStatus() == CommunityConstants.CODE_FORBIDDEN
                        || ex.getCode() == CommunityConstants.CODE_FORBIDDEN) {
                    throw new BusinessException(GatewayErrorCode.FORBIDDEN,
                            nonBlank(ex.getMessage(), "暂无操作权限"), "forbidden", ex);
                }
                return handleRemoteFailure(verifyRemote, pureToken, hintSpaceId,
                        "status=" + ex.getDownstreamStatus() + " " + ex.getMessage(), ex);
            } catch (BusinessException ex) {
                throw ex;
            } catch (Exception ex) {
                return handleRemoteFailure(verifyRemote, pureToken, hintSpaceId, ex.getMessage(), ex);
            }
        }

        if (jwtTokenVerifier != null) {
            return verifyLocally(pureToken, hintSpaceId);
        }
        throw new BusinessException(GatewayErrorCode.IDENTITY_UNAVAILABLE, "身份服务不可用", "identity_unavailable");
    }

    /**
     * 查询指定用户加入的全部空间 ID 列表（优先命中 Caffeine TTL 本地缓存，失败时降级空列表）。
     */
    public List<Long> getUserSpaceIds(long userId) {
        if (accountFeignClient == null || userId <= 0L) {
            return Collections.emptyList();
        }
        List<Long> cached = userSpaceCache.getIfPresent(userId);
        if (cached != null) {
            return cached;
        }
        try {
            ApiResponse<UserSpacesResponse> response = accountFeignClient.getUserSpaces(userId);
            if (response == null || !response.isSuccess() || response.getData() == null
                    || response.getData().getSpaces() == null) {
                return Collections.emptyList();
            }
            List<Long> ids = new ArrayList<>();
            for (UserSpaceMembershipDTO item : response.getData().getSpaces()) {
                if (item != null && item.getSpaceId() != null && item.getSpaceId() > 0L) {
                    ids.add(item.getSpaceId());
                }
            }
            List<Long> immutable = List.copyOf(ids);
            userSpaceCache.put(userId, immutable);
            return immutable;
        } catch (Exception ex) {
            log.warn("查询用户所属空间列表失败 uid={} err={}", userId, ex.getMessage());
            return Collections.emptyList();
        }
    }

    private UserContext handleRemoteFailure(
            boolean verifyRemote,
            String pureToken,
            long hintSpaceId,
            String detail,
            Throwable cause
    ) {
        if (!verifyRemote && jwtTokenVerifier != null) {
            log.warn("account-service 远端验签不可用（{}），降级本地 HS256 验签", detail);
            return verifyLocally(pureToken, hintSpaceId);
        }
        log.error("account-service 远端验签失败: {}", detail);
        throw new BusinessException(GatewayErrorCode.IDENTITY_UNAVAILABLE,
                nonBlank(detail, "身份服务不可用"), "identity_unavailable", cause);
    }

    private UserContext verifyLocally(String pureToken, long hintSpaceId) {
        try {
            JwtClaims claims = jwtTokenVerifier.verifyAccessToken(pureToken);
            Long resolvedSpaceId = hintSpaceId > 0L ? hintSpaceId : claims.spaceId();
            return UserContext.builder()
                    .userId(claims.userId())
                    .spaceId(resolvedSpaceId)
                    .role(CommunityConstants.normalizeRole(claims.role()))
                    .username(claims.username() != null ? claims.username() : "")
                    .token(pureToken)
                    .tokenId(claims.jti())
                    .authenticated(true)
                    .build();
        } catch (JwtValidationException ex) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, ex.getMessage(), "unauthorized", ex);
        }
    }

    private long resolveUserSpaceCacheTtlNanos() {
        int ttlSec = dynamicConfigService != null
                ? dynamicConfigService.getUserSpaceCacheTtlSeconds()
                : DEFAULT_USER_SPACE_TTL_SECONDS;
        return Duration.ofSeconds(Math.max(ttlSec, 1)).toNanos();
    }

    private static String nonBlank(String raw, String fallback) {
        return (raw != null && !raw.isBlank()) ? raw : fallback;
    }
}
