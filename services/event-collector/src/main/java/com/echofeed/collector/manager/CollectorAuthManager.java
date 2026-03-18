package com.echofeed.collector.manager;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import com.echofeed.collector.config.EventCollectorProperties;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.security.jwt.JwtValidationException;
import org.springframework.context.annotation.Lazy;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 埋点采集认证管理器：
 * <ul>
 *     <li>默认优先复用 {@code base-security-starter} 的 {@link JwtTokenVerifier} 执行本地 HS256 无状态验签，低延迟适配高并发上报；</li>
 *     <li>当开启 {@code echofeed.collector.auth.verify-remote=true} 或未配置本地 JWT 密钥时，
 *         通过声明式 {@link AccountFeignClient#verifyToken(String)} 走 OpenFeign + Nacos 远端实时校验。</li>
 * </ul>
 */
@Component
public class CollectorAuthManager implements TokenVerifier {

    private final JwtTokenVerifier localVerifier;
    private final AccountFeignClient accountFeignClient;
    private final EventCollectorProperties properties;

    public CollectorAuthManager(
            @Nullable JwtTokenVerifier localVerifier,
            @Nullable @Lazy AccountFeignClient accountFeignClient,
            EventCollectorProperties properties
    ) {
        this.localVerifier = localVerifier;
        this.accountFeignClient = accountFeignClient;
        this.properties = properties != null ? properties : new EventCollectorProperties();
    }

    @Override
    public UserContext verify(String rawAuthHeader) {
        boolean verifyRemote = properties.getAuth() != null && properties.getAuth().isVerifyRemote();
        if (verifyRemote && accountFeignClient != null) {
            return verifyViaRemote(rawAuthHeader);
        }
        if (localVerifier != null) {
            return verifyLocally(rawAuthHeader);
        }
        if (accountFeignClient != null) {
            return verifyViaRemote(rawAuthHeader);
        }
        throw new JwtValidationException(
                JwtValidationException.FailureReason.INVALID_TOKEN,
                "未配置可用的令牌验签器"
        );
    }

    private UserContext verifyLocally(String rawAuthHeader) {
        UserContext userContext = localVerifier.verifyToUserContext(rawAuthHeader, null);
        if (userContext == null || !userContext.isAuthenticated()
                || userContext.getUserId() == null || userContext.getUserId() <= 0L) {
            throw new JwtValidationException(
                    JwtValidationException.FailureReason.INVALID_TOKEN,
                    "JWT 缺少有效用户 ID"
            );
        }
        return userContext;
    }

    private UserContext verifyViaRemote(String rawAuthHeader) {
        // 先校验认证方案并规范化为标准 Bearer 请求头，避免将非法非 Bearer 头透传至下游
        String pureToken = JwtTokenVerifier.extractBearerToken(rawAuthHeader);
        String bearerAuthorization = SecurityHeaders.BEARER_PREFIX + pureToken;

        ApiResponse<VerifyTokenResultDTO> response = accountFeignClient.verifyToken(bearerAuthorization);
        if (response == null || !response.isSuccess() || response.getData() == null) {
            throw new JwtValidationException(
                    JwtValidationException.FailureReason.INVALID_TOKEN,
                    "远端令牌核验未返回成功结果"
            );
        }
        VerifyTokenResultDTO data = response.getData();
        if (data.getUserId() == null || data.getUserId() <= 0L) {
            throw new JwtValidationException(
                    JwtValidationException.FailureReason.INVALID_TOKEN,
                    "远端令牌核验未返回有效用户 ID"
            );
        }
        Long spaceId = (data.getPrimarySpaceId() != null && data.getPrimarySpaceId() > 0L)
                ? data.getPrimarySpaceId()
                : null;
        return UserContext.builder()
                .userId(data.getUserId())
                .spaceId(spaceId)
                .username(data.getUsername())
                .role(data.getRole())
                .token(pureToken)
                .authenticated(true)
                .build();
    }
}
