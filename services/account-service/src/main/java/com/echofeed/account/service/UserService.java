package com.echofeed.account.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.echofeed.api.account.dto.UserInfoDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.account.constant.AccountConstants;
import com.echofeed.account.converter.UserConverter;
import com.echofeed.account.dto.UpdateProfileRequest;
import com.echofeed.account.entity.UserEntity;
import com.echofeed.account.entity.UserSpaceDetailRow;
import com.echofeed.account.enums.UserRole;
import com.echofeed.account.manager.UserProfileCacheManager;
import com.echofeed.account.mapper.UserMapper;
import com.echofeed.account.mapper.UserSpaceMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 用户资料单查、批量查询与个人资料更新服务（配合纯 Redisson Cache-Aside 与 Pipeline 批量回填）。
 */
@Slf4j
@Service
@Validated
@RequiredArgsConstructor
public class UserService {

    private final UserMapper userMapper;
    private final UserSpaceMapper userSpaceMapper;
    private final UserProfileCacheManager cacheManager;
    private final UserConverter userConverter;

    /**
     * 按用户 ID 查询完整资料（优先读 Redis 缓存，未命中回源 PG 并回填缓存）。
     */
    public UserInfoDTO getUserById(long userId) {
        if (userId <= 0L) {
            throw BusinessException.badRequest("无效的用户 ID");
        }

        Optional<UserInfoDTO> cached = cacheManager.getUserProfileQuietly(userId);
        if (cached.isPresent()) {
            return cached.get();
        }

        UserInfoDTO profile = loadUserProfileFromDb(userId);
        cacheManager.putProfileQuietly(profile, "回填资料缓存失败");
        return profile;
    }

    /**
     * 对外资料查询：本人或管理员返回完整资料（含邮箱），其余访问者脱敏省略邮箱字段。
     */
    public UserInfoDTO getPublicUserById(long userId, Long viewerId, String viewerRole) {
        UserInfoDTO profile = getUserById(userId);
        boolean canSeeEmail = (viewerId != null && viewerId == userId) || UserRole.isAdmin(viewerRole);
        if (canSeeEmail) {
            return profile;
        }
        return userConverter.copyWithoutEmail(profile);
    }

    /**
     * 批量查询用户资料（先 Pipeline 批量读缓存，未命中合并单次回源 PG，再 Pipeline 单次 RTT 批量回填缓存并保持入参顺序）。
     */
    public List<UserInfoDTO> batchGetUsersByIds(List<Long> userIds) {
        List<Long> dedup = dedupePositiveIds(userIds);
        if (dedup.isEmpty()) {
            return Collections.emptyList();
        }
        if (dedup.size() > AccountConstants.MAX_BATCH_QUERY_SIZE) {
            throw BusinessException.badRequest(
                    "单次批量查询最多支持 " + AccountConstants.MAX_BATCH_QUERY_SIZE + " 个用户 ID");
        }

        Map<Long, UserInfoDTO> byId = new LinkedHashMap<>(dedup.size());
        Map<Long, UserInfoDTO> cachedMap = cacheManager.multiGetUserProfilesQuietly(dedup);
        if (!cachedMap.isEmpty()) {
            byId.putAll(cachedMap);
        }

        List<Long> missing = new ArrayList<>();
        for (Long uid : dedup) {
            if (!byId.containsKey(uid)) {
                missing.add(uid);
            }
        }

        if (!missing.isEmpty()) {
            List<UserEntity> users = userMapper.selectByIds(missing);
            Map<Long, Long> primarySpaces = resolvePrimarySpaceIds(missing);
            List<UserInfoDTO> newlyLoaded = new ArrayList<>(users != null ? users.size() : 0);
            if (users != null) {
                for (UserEntity entity : users) {
                    long primarySpaceId = primarySpaces.getOrDefault(entity.getId(), 0L);
                    UserInfoDTO profile = userConverter.toUserInfo(entity, primarySpaceId);
                    byId.put(entity.getId(), profile);
                    newlyLoaded.add(profile);
                }
            }
            // 使用 Redisson RBatch Pipeline 单次 RTT 批量回填，消除循环单写 RTT
            cacheManager.batchPutProfilesQuietly(newlyLoaded, "批量回填用户资料缓存失败");
        }

        List<UserInfoDTO> result = new ArrayList<>(byId.size());
        for (Long uid : dedup) {
            UserInfoDTO info = byId.get(uid);
            if (info != null) {
                result.add(info);
            }
        }
        return result;
    }

    /**
     * 更新当前登录用户的昵称、头像与个人简介，并在数据库事务提交后执行缓存清理与回填。
     */
    @Transactional(rollbackFor = Exception.class)
    public UserInfoDTO updateMe(long userId, @Valid @NotNull(message = "请求体不能为空") UpdateProfileRequest request) {
        if (userId <= 0L) {
            throw BusinessException.badRequest("无效的用户 ID");
        }

        String nickname = request.getNickname() != null ? request.getNickname().trim() : null;
        String avatarUrl = request.getAvatarUrl() != null ? request.getAvatarUrl().trim() : null;
        String bio = request.getBio() != null ? request.getBio().trim() : null;

        boolean hasUpdate = nickname != null || avatarUrl != null || bio != null;
        if (hasUpdate) {
            LambdaUpdateWrapper<UserEntity> wrapper = new LambdaUpdateWrapper<UserEntity>()
                    .eq(UserEntity::getId, userId);
            if (nickname != null) {
                wrapper.set(UserEntity::getNickname, nickname);
            }
            if (avatarUrl != null) {
                wrapper.set(UserEntity::getAvatarUrl, avatarUrl);
            }
            if (bio != null) {
                wrapper.set(UserEntity::getBio, bio);
            }
            // 传入空实体触发 AuditMetaObjectHandler 自动填充 updatedAt，同时保持精准列更新
            int updated = userMapper.update(new UserEntity(), wrapper);
            if (updated == 0) {
                throw BusinessException.notFound("用户不存在");
            }
        }

        UserInfoDTO profile = loadUserProfileFromDb(userId);
        // 严禁在事务内执行 Redis I/O：统一延迟至事务提交后先删后刷资料缓存
        cacheManager.runAfterCommit(() -> {
            if (hasUpdate) {
                cacheManager.evictProfileQuietly(userId, "清除用户资料缓存失败");
            }
            cacheManager.putProfileQuietly(profile, "回填更新后用户资料缓存失败");
        });
        return profile;
    }

    /**
     * 过滤并保序去重正整数 ID 列表。
     */
    public static List<Long> dedupePositiveIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> unique = new LinkedHashSet<>(ids.size());
        for (Long id : ids) {
            if (id != null && id > 0L) {
                unique.add(id);
            }
        }
        return new ArrayList<>(unique);
    }

    private UserInfoDTO loadUserProfileFromDb(long userId) {
        UserEntity entity = userMapper.selectById(userId);
        if (entity == null) {
            throw BusinessException.notFound("用户不存在");
        }
        Long spaceId = userSpaceMapper.selectPrimarySpaceId(userId);
        return userConverter.toUserInfo(entity, spaceId != null ? spaceId : 0L);
    }

    private Map<Long, Long> resolvePrimarySpaceIds(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<UserSpaceDetailRow> rows = userSpaceMapper.listSpacesByUserIds(userIds);
        Map<Long, Long> primaryByUser = new LinkedHashMap<>(userIds.size());
        if (rows != null) {
            for (UserSpaceDetailRow row : rows) {
                primaryByUser.putIfAbsent(row.getUserId(), row.getSpaceId());
            }
        }
        return primaryByUser;
    }
}
