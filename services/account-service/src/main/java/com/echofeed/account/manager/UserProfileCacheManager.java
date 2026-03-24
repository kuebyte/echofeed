package com.echofeed.account.manager;

import com.echofeed.api.account.dto.UserInfoDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.exception.ErrorCode;
import io.github.kuebyte.base.redis.RedisBatchHelper;
import io.github.kuebyte.base.security.config.SecurityProperties;
import com.echofeed.account.config.AccountProperties;
import com.echofeed.account.constant.AccountConstants;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 基于纯 Redisson（{@link StringCodec#INSTANCE}）与 {@link RedisBatchHelper} Pipeline 的用户资料缓存及 JWT 黑名单管理器。
 * <p>
 * 严格保持既有 Redis 键与纯文本/JSON 契约不变：
 * <ul>
 *     <li>资料缓存：{@code account:user:profile:<uid>} -> 纯 UTF-8 JSON 字符串（无类型头）</li>
 *     <li>JWT 黑名单：{@code account:jwt:blacklist:<jti>} -> 字符串 {@code "1"}</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "echofeed.account.redis-cache",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class UserProfileCacheManager {

    private final RedissonClient redissonClient;
    private final RedisBatchHelper redisBatchHelper;
    private final ObjectMapper objectMapper;
    private final String profileKeyPrefix;
    private final String blacklistKeyPrefix;
    private final Duration profileTtl;

    @Autowired
    public UserProfileCacheManager(
            RedissonClient redissonClient,
            ObjectProvider<RedisBatchHelper> redisBatchHelperProvider,
            ObjectMapper objectMapper,
            AccountProperties accountProperties,
            SecurityProperties securityProperties
    ) {
        this(
                redissonClient,
                redisBatchHelperProvider != null ? redisBatchHelperProvider.getIfAvailable() : null,
                objectMapper,
                accountProperties != null ? accountProperties.getProfileCacheKeyPrefix() : null,
                (securityProperties != null && securityProperties.getJwt() != null)
                        ? securityProperties.getJwt().getBlacklistKeyPrefix()
                        : null,
                accountProperties != null ? accountProperties.resolveEffectiveProfileCacheTtl() : null
        );
    }

    public UserProfileCacheManager(
            RedissonClient redissonClient,
            RedisBatchHelper redisBatchHelper,
            ObjectMapper objectMapper,
            String profileKeyPrefix,
            String blacklistKeyPrefix,
            Duration profileTtl
    ) {
        if (redissonClient == null) {
            throw new IllegalArgumentException("cache: redissonClient 不能为空");
        }
        if (objectMapper == null) {
            throw new IllegalArgumentException("cache: objectMapper 不能为空");
        }
        this.redissonClient = redissonClient;
        this.redisBatchHelper = redisBatchHelper != null ? redisBatchHelper : new RedisBatchHelper(redissonClient);
        this.objectMapper = objectMapper;
        this.profileKeyPrefix = (profileKeyPrefix != null && !profileKeyPrefix.isBlank())
                ? profileKeyPrefix
                : AccountConstants.DEFAULT_PROFILE_KEY_PREFIX;
        this.blacklistKeyPrefix = (blacklistKeyPrefix != null && !blacklistKeyPrefix.isBlank())
                ? blacklistKeyPrefix
                : AccountConstants.DEFAULT_JWT_BLACKLIST_KEY_PREFIX;
        this.profileTtl = (profileTtl != null && !profileTtl.isZero() && !profileTtl.isNegative())
                ? profileTtl
                : Duration.ofMinutes(5);
    }

    /**
     * 供离线单测子类扩展的受保护无参构造器。
     */
    protected UserProfileCacheManager() {
        this.redissonClient = null;
        this.redisBatchHelper = null;
        this.objectMapper = null;
        this.profileKeyPrefix = AccountConstants.DEFAULT_PROFILE_KEY_PREFIX;
        this.blacklistKeyPrefix = AccountConstants.DEFAULT_JWT_BLACKLIST_KEY_PREFIX;
        this.profileTtl = Duration.ofMinutes(5);
    }

    /**
     * 拼接指定 jti 对应的完整 Redis JWT 黑名单键名。
     */
    public String blacklistKey(String jti) {
        return blacklistKeyPrefix + jti;
    }

    /**
     * 拼接指定用户 ID 对应的完整 Redis 资料缓存键名。
     */
    public String profileKey(long userId) {
        return profileKeyPrefix + userId;
    }

    /**
     * 将指定 JWT 的 jti 写入 Redis 黑名单直至原令牌过期；Redis 异常时映射为 503 业务异常（安全闭环，不静默放行）。
     */
    public void blacklistToken(String jti, Duration ttl) {
        if (jti == null || jti.isBlank() || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        try {
            redissonClient.<String>getBucket(blacklistKey(jti), StringCodec.INSTANCE).set("1", ttl);
        } catch (RuntimeException ex) {
            log.error("cache: 写入 JWT 黑名单失败 jti={}", jti, ex);
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "认证缓存服务暂不可用", "cache_unavailable", ex);
        }
    }

    /**
     * 检查指定 jti 是否处于 Redis 黑名单中；Redis 异常时映射为 503 业务异常（绝不绕过吊销检查）。
     */
    public boolean isTokenBlacklisted(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        try {
            return redissonClient.<String>getBucket(blacklistKey(jti), StringCodec.INSTANCE).isExists();
        } catch (RuntimeException ex) {
            log.error("cache: 查询 JWT 黑名单失败 jti={}", jti, ex);
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "认证缓存服务暂不可用", "cache_unavailable", ex);
        }
    }

    /**
     * 读取单个用户的资料缓存。
     */
    public Optional<UserInfoDTO> getUserProfile(long userId) {
        if (userId <= 0L) {
            return Optional.empty();
        }
        String raw = redissonClient.<String>getBucket(profileKey(userId), StringCodec.INSTANCE).get();
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(deserializeProfile(raw));
    }

    /**
     * 降级容错读取单个用户资料缓存（缓存故障时记录告警并返回 empty 回源数据库）。
     */
    public Optional<UserInfoDTO> getUserProfileQuietly(long userId) {
        try {
            return getUserProfile(userId);
        } catch (RuntimeException ex) {
            log.warn("cache: 读取用户资料缓存失败 uid={} err={}", userId, ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 基于 Redisson {@code RBatch} Pipeline 批量读取多个用户的资料缓存。
     */
    public Map<Long, UserInfoDTO> multiGetUserProfiles(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<String> keys = new ArrayList<>(userIds.size());
        for (Long uid : userIds) {
            if (uid != null && uid > 0L) {
                keys.add(profileKey(uid));
            }
        }
        if (keys.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<String, String> rawMap = redisBatchHelper.batchGetStrings(keys);
        if (rawMap.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<Long, UserInfoDTO> result = new LinkedHashMap<>(rawMap.size());
        for (Long uid : userIds) {
            if (uid == null || uid <= 0L) {
                continue;
            }
            String raw = rawMap.get(profileKey(uid));
            if (raw == null || raw.isBlank()) {
                continue;
            }
            try {
                UserInfoDTO profile = deserializeProfile(raw);
                if (profile != null && uid.equals(profile.getUserId())) {
                    result.put(uid, profile);
                }
            } catch (RuntimeException ex) {
                log.warn("cache: 反序列化批量用户缓存条目失败 uid={} err={}", uid, ex.getMessage());
            }
        }
        return result;
    }

    /**
     * 降级容错批量读取多个用户的资料缓存。
     */
    public Map<Long, UserInfoDTO> multiGetUserProfilesQuietly(List<Long> userIds) {
        try {
            Map<Long, UserInfoDTO> cached = multiGetUserProfiles(userIds);
            return cached != null ? cached : Collections.emptyMap();
        } catch (RuntimeException ex) {
            log.warn("cache: 批量读取资料缓存失败 err={}", ex.getMessage());
            return Collections.emptyMap();
        }
    }

    /**
     * 写入或刷新单个用户的资料缓存。
     */
    public void setUserProfile(UserInfoDTO profile) {
        if (profile == null || profile.getUserId() == null || profile.getUserId() <= 0L) {
            return;
        }
        String raw = serializeProfile(profile);
        redissonClient.<String>getBucket(profileKey(profile.getUserId()), StringCodec.INSTANCE)
                .set(raw, profileTtl);
    }

    /**
     * 基于 Redisson {@code RBatch} Pipeline 单次 RTT 批量回填多个用户资料缓存，消除循环单写 RTT。
     */
    public void batchSetUserProfiles(Collection<UserInfoDTO> profiles) {
        if (profiles == null || profiles.isEmpty()) {
            return;
        }
        Map<String, String> entries = new LinkedHashMap<>(profiles.size());
        for (UserInfoDTO profile : profiles) {
            if (profile == null || profile.getUserId() == null || profile.getUserId() <= 0L) {
                continue;
            }
            entries.put(profileKey(profile.getUserId()), serializeProfile(profile));
        }
        if (entries.isEmpty()) {
            return;
        }
        redisBatchHelper.batchSetStrings(entries, profileTtl);
    }

    /**
     * 删除单个用户的资料缓存。
     */
    public void deleteUserProfile(long userId) {
        if (userId <= 0L) {
            return;
        }
        redissonClient.<String>getBucket(profileKey(userId), StringCodec.INSTANCE).delete();
    }

    /**
     * 降级容错写入单个用户资料缓存（缓存写失败不影响主流程）。
     */
    public void putProfileQuietly(UserInfoDTO profile, String actionDesc) {
        if (profile == null || profile.getUserId() == null || profile.getUserId() <= 0L) {
            return;
        }
        try {
            setUserProfile(profile);
        } catch (RuntimeException ex) {
            log.warn("cache: {} uid={} err={}", actionDesc, profile.getUserId(), ex.getMessage());
        }
    }

    /**
     * 降级容错 Pipeline 批量回填用户资料缓存。
     */
    public void batchPutProfilesQuietly(Collection<UserInfoDTO> profiles, String actionDesc) {
        if (profiles == null || profiles.isEmpty()) {
            return;
        }
        try {
            batchSetUserProfiles(profiles);
        } catch (RuntimeException ex) {
            log.warn("cache: {} count={} err={}", actionDesc, profiles.size(), ex.getMessage());
        }
    }

    /**
     * 降级容错删除单个用户资料缓存。
     */
    public void evictProfileQuietly(long userId, String actionDesc) {
        if (userId <= 0L) {
            return;
        }
        try {
            deleteUserProfile(userId);
        } catch (RuntimeException ex) {
            log.warn("cache: {} uid={} err={}", actionDesc, userId, ex.getMessage());
        }
    }

    /**
     * 在当前数据库事务提交后执行缓存写入；若当前无活跃事务则立即执行（严禁在事务体内执行 Redis I/O）。
     */
    public void putProfileAfterCommit(UserInfoDTO profile, String actionDesc) {
        if (profile == null || profile.getUserId() == null || profile.getUserId() <= 0L) {
            return;
        }
        runAfterCommit(() -> putProfileQuietly(profile, actionDesc));
    }

    /**
     * 在当前数据库事务提交后执行缓存清理；若当前无活跃事务则立即执行（防止事务回滚造成脏删/脏写）。
     */
    public void evictProfileAfterCommit(long userId, String actionDesc) {
        if (userId <= 0L) {
            return;
        }
        runAfterCommit(() -> evictProfileQuietly(userId, actionDesc));
    }

    /**
     * 注册事务提交后回调，确保所有 Redis 副作用仅在 PG 事务真正提交成功后触发。
     */
    public void runAfterCommit(Runnable action) {
        if (action == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
            return;
        }
        action.run();
    }

    private String serializeProfile(UserInfoDTO profile) {
        try {
            return objectMapper.writeValueAsString(profile);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化用户资料缓存 JSON 失败", ex);
        }
    }

    private UserInfoDTO deserializeProfile(String raw) {
        try {
            return objectMapper.readValue(raw, UserInfoDTO.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("反序列化用户资料缓存 JSON 失败: " + ex.getMessage(), ex);
        }
    }
}
