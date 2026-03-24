package com.echofeed.account.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.exception.ErrorCode;
import io.github.kuebyte.base.id.IdGenerator;
import io.github.kuebyte.base.security.config.SecurityProperties;
import io.github.kuebyte.base.security.jwt.JwtClaims;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.security.jwt.JwtValidationException;
import com.echofeed.account.config.AccountProperties;
import com.echofeed.account.constant.AccountConstants;
import com.echofeed.account.converter.UserConverter;
import com.echofeed.account.dto.LoginRequest;
import com.echofeed.account.dto.RegisterRequest;
import com.echofeed.account.entity.SpaceEntity;
import com.echofeed.account.entity.UserEntity;
import com.echofeed.account.entity.UserSpaceEntity;
import com.echofeed.account.enums.SpaceMemberRole;
import com.echofeed.account.enums.SpaceStatus;
import com.echofeed.account.enums.UniqueViolationKind;
import com.echofeed.account.enums.UserRole;
import com.echofeed.account.enums.UserStatus;
import com.echofeed.account.manager.UserProfileCacheManager;
import com.echofeed.account.mapper.SpaceMapper;
import com.echofeed.account.mapper.UserMapper;
import com.echofeed.account.mapper.UserSpaceMapper;
import com.echofeed.account.vo.AuthVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/**
 * 认证与令牌生命周期核心服务：负责注册、登录、Refresh 轮换、退出拉黑与实时 Token 校验。
 */
@Slf4j
@Service
@Validated
@RequiredArgsConstructor
public class AuthService {

    private final AccountProperties accountProperties;
    private final SecurityProperties securityProperties;
    private final UserMapper userMapper;
    private final SpaceMapper spaceMapper;
    private final UserSpaceMapper userSpaceMapper;
    private final UserProfileCacheManager cacheManager;
    private final IdGenerator idGenerator;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtTokenVerifier jwtTokenVerifier;
    private final UserService userService;
    private final UserConverter userConverter;
    private final BCryptPasswordEncoder passwordEncoder;

    /**
     * 注册新账号：BCrypt 密码哈希、Leaf-Segment 发号、事务内原子落库并自动入默认空间，事务提交后回填资料缓存。
     */
    @Transactional(rollbackFor = Exception.class)
    public AuthVO register(@Valid @NotNull(message = "请求体不能为空") RegisterRequest input) {
        String username = input.getUsername().trim();
        String rawPassword = input.getPassword();
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > AccountConstants.BCRYPT_MAX_PASSWORD_BYTES) {
            throw BusinessException.badRequest("密码长度须在 6 到 72 字节之间");
        }

        String rawEmail = trimOrEmpty(input.getEmail());
        String normalizedEmail = rawEmail.isEmpty() ? null : rawEmail.toLowerCase(Locale.ROOT);

        String rawNickname = trimOrEmpty(input.getNickname());
        String nickname = rawNickname.isEmpty() ? username : rawNickname;

        // 前置唯一性校验，提前返回清晰冲突提示（并发竞争仍由数据库唯一约束兜底）
        if (userMapper.exists(new LambdaQueryWrapper<UserEntity>().eq(UserEntity::getUsername, username))) {
            throw BusinessException.conflict("用户名已被占用");
        }
        if (normalizedEmail != null
                && userMapper.exists(new LambdaQueryWrapper<UserEntity>().eq(UserEntity::getEmail, normalizedEmail))) {
            throw BusinessException.conflict("邮箱已被注册");
        }

        String passwordHash = passwordEncoder.encode(rawPassword);
        long userId = idGenerator.nextId(AccountConstants.BIZ_TAG_USER);

        UserEntity userEntity = UserEntity.builder()
                .id(userId)
                .username(username)
                .email(normalizedEmail)
                .passwordHash(passwordHash)
                .nickname(nickname)
                .avatarUrl("")
                .bio("")
                .role(UserRole.USER.getCode())
                .status(UserStatus.ACTIVE.getCode())
                .build();

        UserSpaceEntity defaultMembership = null;
        long primarySpaceId = 0L;
        String defaultSpaceSlug = resolveDefaultSpaceSlug();
        if (!defaultSpaceSlug.isEmpty()) {
            SpaceEntity defSpace = spaceMapper.selectOne(new LambdaQueryWrapper<SpaceEntity>()
                    .eq(SpaceEntity::getSlug, defaultSpaceSlug)
                    .last("LIMIT 1"));
            if (defSpace != null && SpaceStatus.isActive(defSpace.getStatus())) {
                long relId = idGenerator.nextId(AccountConstants.BIZ_TAG_USER_SPACE);
                defaultMembership = UserSpaceEntity.builder()
                        .id(relId)
                        .userId(userId)
                        .spaceId(defSpace.getId())
                        .memberRole(SpaceMemberRole.MEMBER.getCode())
                        .joinedAt(Instant.now())
                        .build();
                primarySpaceId = defSpace.getId();
            } else {
                log.warn("auth: 默认空间 slug='{}' 不存在或未启用，新用户 user_id={} 暂不自动入圈",
                        defaultSpaceSlug, userId);
            }
        }

        try {
            userMapper.insert(userEntity);
            if (defaultMembership != null) {
                userSpaceMapper.insert(defaultMembership);
            }
        } catch (RuntimeException ex) {
            throw UniqueViolationKind.translateUserViolation(ex);
        }

        UserInfoDTO profile = userConverter.toUserInfo(userEntity, primarySpaceId);
        // 严禁在事务体内执行 Redis 写入，注册事务提交后异步语义回调回填缓存
        cacheManager.putProfileAfterCommit(profile, "写入新用户资料缓存失败");

        return issueAuthVO(profile);
    }

    /**
     * 账号密码登录：支持 account / username / email 三选一，校验 BCrypt 密文与封禁态后签发双令牌。
     */
    public AuthVO login(@Valid @NotNull(message = "账号和密码不能为空") LoginRequest input) {
        String account = firstNonBlank(input.getAccount(), input.getUsername(), input.getEmail());
        String lowerAccount = account.toLowerCase(Locale.ROOT);
        String password = input.getPassword();

        UserEntity user = userMapper.selectOne(new LambdaQueryWrapper<UserEntity>()
                .and(w -> w.eq(UserEntity::getUsername, account).or().eq(UserEntity::getEmail, lowerAccount))
                .last("LIMIT 1"));
        if (user == null || !matchesPasswordSafely(password, user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "用户名/邮箱或密码错误", "invalid_credentials");
        }

        if (!UserStatus.isActive(user.getStatus())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号已被封禁，无法登录", "account_banned");
        }

        long primarySpaceId = resolvePrimarySpaceId(user.getId());
        UserInfoDTO profile = userConverter.toUserInfo(user, primarySpaceId);
        cacheManager.putProfileQuietly(profile, "更新用户资料缓存失败");

        return issueAuthVO(profile);
    }

    /**
     * 使用 Refresh Token 轮换签发新令牌对，并将旧 Refresh Token 的 jti 写入 Redis 黑名单防重放。
     */
    public AuthVO refresh(@NotBlank(message = "refresh_token 不能为空") String refreshToken) {
        JwtClaims claims = verifyRefreshTokenOrThrow(refreshToken);
        if (cacheManager.isTokenBlacklisted(claims.jti())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "刷新令牌已失效，请重新登录", "token_revoked");
        }

        UserEntity user = userMapper.selectById(claims.userId());
        if (user == null) {
            throw BusinessException.unauthorized("用户不存在，请重新登录");
        }
        if (!UserStatus.isActive(user.getStatus())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号已被封禁", "account_banned");
        }

        // 轮换旧 refresh_token：将旧 jti 写入黑名单直至原过期时间，彻底阻断重放
        blacklistIfRemaining(claims);

        long primarySpaceId = resolvePrimarySpaceId(user.getId());
        UserInfoDTO profile = userConverter.toUserInfo(user, primarySpaceId);
        return issueAuthVO(profile);
    }

    /**
     * 退出登录：将当前 Access Token 及可选且归属同一用户的 Refresh Token 写入 Redis 黑名单。
     */
    public void logout(String accessToken, String refreshToken) {
        JwtClaims accessClaims = verifyAccessTokenOrThrow(accessToken);
        blacklistIfRemaining(accessClaims);

        if (refreshToken != null && !refreshToken.isBlank()) {
            try {
                JwtClaims refreshClaims = jwtTokenVerifier.verifyRefreshToken(refreshToken);
                if (refreshClaims.userId() == accessClaims.userId()) {
                    blacklistIfRemaining(refreshClaims);
                }
            } catch (JwtValidationException ex) {
                log.debug("auth: logout 附带的 refresh_token 校验未通过，忽略吊销: {}", ex.getMessage());
            }
        }
    }

    /**
     * 实时校验 Access Token 签名、Redis 黑名单与最新账号封禁状态，返回最新用户身份摘要。
     */
    public VerifyTokenResultDTO verifyToken(String rawToken) {
        JwtClaims claims = verifyAccessTokenOrThrow(rawToken);
        if (cacheManager.isTokenBlacklisted(claims.jti())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录凭证已失效，请重新登录", "token_revoked");
        }

        UserInfoDTO profile;
        try {
            profile = userService.getUserById(claims.userId());
        } catch (BusinessException ex) {
            if (ex.getHttpStatus() == ErrorCode.NOT_FOUND.getHttpStatus()) {
                throw BusinessException.unauthorized("账号不存在或已注销");
            }
            throw ex;
        }

        if (!UserStatus.isActive(profile.getStatus())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号已被封禁", "account_banned");
        }

        return userConverter.toVerifyTokenResult(profile);
    }

    private AuthVO issueAuthVO(UserInfoDTO profile) {
        String accessToken = jwtTokenProvider.signAccessToken(
                profile.getUserId(), profile.getUsername(), profile.getRole());
        String refreshToken = jwtTokenProvider.signRefreshToken(
                profile.getUserId(), profile.getUsername(), profile.getRole());
        Duration accessTtl = (securityProperties != null && securityProperties.getJwt() != null
                && securityProperties.getJwt().getAccessTtl() != null)
                ? securityProperties.getJwt().getAccessTtl()
                : Duration.ofHours(24);
        return AuthVO.builder()
                .user(profile)
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType(AccountConstants.TOKEN_TYPE_BEARER)
                .expiresIn(accessTtl.toSeconds())
                .build();
    }

    private long resolvePrimarySpaceId(long userId) {
        Long spaceId = userSpaceMapper.selectPrimarySpaceId(userId);
        return spaceId != null ? spaceId : 0L;
    }

    private String resolveDefaultSpaceSlug() {
        String configuredSlug = accountProperties != null && accountProperties.getDefaultSpaceSlug() != null
                ? accountProperties.getDefaultSpaceSlug().trim()
                : "";
        return configuredSlug.isEmpty() ? AccountConstants.DEFAULT_SPACE_SLUG : configuredSlug;
    }

    private JwtClaims verifyAccessTokenOrThrow(String rawToken) {
        try {
            return jwtTokenVerifier.verifyAccessToken(rawToken);
        } catch (JwtValidationException ex) {
            throw mapJwtException(ex);
        }
    }

    private JwtClaims verifyRefreshTokenOrThrow(String rawToken) {
        try {
            return jwtTokenVerifier.verifyRefreshToken(rawToken);
        } catch (JwtValidationException ex) {
            throw mapJwtException(ex);
        }
    }

    private static BusinessException mapJwtException(JwtValidationException ex) {
        if (ex.isExpired()) {
            return BusinessException.unauthorized("登录凭证已过期，请重新登录");
        }
        if (ex.isWrongTokenType()) {
            return BusinessException.unauthorized("令牌类型不正确");
        }
        return BusinessException.unauthorized("无效的登录凭证");
    }

    private void blacklistIfRemaining(JwtClaims claims) {
        if (claims == null || claims.expiresAt() == null) {
            return;
        }
        Duration ttl = Duration.between(Instant.now(), claims.expiresAt());
        if (!ttl.isNegative() && !ttl.isZero()) {
            cacheManager.blacklistToken(claims.jti(), ttl);
        }
    }

    private boolean matchesPasswordSafely(String rawPassword, String passwordHash) {
        if (rawPassword == null || passwordHash == null || passwordHash.isBlank()) {
            return false;
        }
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > AccountConstants.BCRYPT_MAX_PASSWORD_BYTES) {
            return false;
        }
        try {
            return passwordEncoder.matches(rawPassword, passwordHash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static String trimOrEmpty(String value) {
        return value != null ? value.trim() : "";
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "";
    }
}
