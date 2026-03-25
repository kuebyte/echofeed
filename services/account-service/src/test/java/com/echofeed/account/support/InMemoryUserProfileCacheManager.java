package com.echofeed.account.support;

import com.echofeed.api.account.dto.UserInfoDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.exception.ErrorCode;
import com.echofeed.account.manager.UserProfileCacheManager;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 线程安全的内存资料缓存与 JWT 黑名单测试替身，用于离线单元与端到端测试。
 */
public class InMemoryUserProfileCacheManager extends UserProfileCacheManager {

    private final Map<String, Instant> blacklist = new ConcurrentHashMap<>();
    private final Map<Long, UserInfoDTO> profiles = new ConcurrentHashMap<>();
    private final Map<Long, AtomicInteger> deleteCounters = new ConcurrentHashMap<>();
    private final AtomicInteger batchSetCallCounter = new AtomicInteger();
    private final AtomicBoolean simulateBlacklistOutage = new AtomicBoolean(false);

    public void clear() {
        blacklist.clear();
        profiles.clear();
        deleteCounters.clear();
        batchSetCallCounter.set(0);
        simulateBlacklistOutage.set(false);
    }

    public void setSimulateBlacklistOutage(boolean fail) {
        simulateBlacklistOutage.set(fail);
    }

    public int deleteCount(long userId) {
        AtomicInteger counter = deleteCounters.get(userId);
        return counter != null ? counter.get() : 0;
    }

    public int batchSetCallCount() {
        return batchSetCallCounter.get();
    }

    public boolean hasCachedProfile(long userId) {
        return profiles.containsKey(userId);
    }

    @Override
    public void blacklistToken(String jti, Duration ttl) {
        if (simulateBlacklistOutage.get()) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "认证缓存服务暂不可用", "cache_unavailable");
        }
        if (jti == null || jti.isBlank() || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        blacklist.put(jti, Instant.now().plus(ttl));
    }

    @Override
    public boolean isTokenBlacklisted(String jti) {
        if (simulateBlacklistOutage.get()) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "认证缓存服务暂不可用", "cache_unavailable");
        }
        if (jti == null || jti.isBlank()) {
            return false;
        }
        Instant exp = blacklist.get(jti);
        return exp != null && Instant.now().isBefore(exp);
    }

    @Override
    public Optional<UserInfoDTO> getUserProfile(long userId) {
        UserInfoDTO cached = profiles.get(userId);
        return cached != null ? Optional.of(copyOf(cached)) : Optional.empty();
    }

    @Override
    public Map<Long, UserInfoDTO> multiGetUserProfiles(List<Long> userIds) {
        Map<Long, UserInfoDTO> out = new LinkedHashMap<>();
        if (userIds == null) {
            return out;
        }
        for (Long uid : userIds) {
            if (uid != null) {
                UserInfoDTO cached = profiles.get(uid);
                if (cached != null) {
                    out.put(uid, copyOf(cached));
                }
            }
        }
        return out;
    }

    @Override
    public void setUserProfile(UserInfoDTO profile) {
        if (profile == null || profile.getUserId() == null || profile.getUserId() <= 0L) {
            return;
        }
        profiles.put(profile.getUserId(), copyOf(profile));
    }

    @Override
    public void batchSetUserProfiles(Collection<UserInfoDTO> batch) {
        if (batch == null || batch.isEmpty()) {
            return;
        }
        batchSetCallCounter.incrementAndGet();
        for (UserInfoDTO profile : batch) {
            setUserProfile(profile);
        }
    }

    @Override
    public void deleteUserProfile(long userId) {
        profiles.remove(userId);
        deleteCounters.computeIfAbsent(userId, k -> new AtomicInteger()).incrementAndGet();
    }

    private static UserInfoDTO copyOf(UserInfoDTO src) {
        return UserInfoDTO.builder()
                .userId(src.getUserId())
                .username(src.getUsername())
                .email(src.getEmail())
                .nickname(src.getNickname())
                .avatarUrl(src.getAvatarUrl())
                .bio(src.getBio())
                .role(src.getRole())
                .status(src.getStatus())
                .primarySpaceId(src.getPrimarySpaceId())
                .createdAt(src.getCreatedAt())
                .updatedAt(src.getUpdatedAt())
                .build();
    }
}
