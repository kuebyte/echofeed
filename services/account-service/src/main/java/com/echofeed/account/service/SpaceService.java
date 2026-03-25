package com.echofeed.account.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.id.IdGenerator;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import com.echofeed.account.constant.AccountConstants;
import com.echofeed.account.converter.SpaceConverter;
import com.echofeed.account.dto.CreateSpaceRequest;
import com.echofeed.account.dto.UpdateSpaceRequest;
import com.echofeed.account.entity.SpaceEntity;
import com.echofeed.account.entity.UserSpaceDetailRow;
import com.echofeed.account.entity.UserSpaceEntity;
import com.echofeed.account.enums.SpaceMemberRole;
import com.echofeed.account.enums.SpaceStatus;
import com.echofeed.account.enums.SpaceVisibility;
import com.echofeed.account.enums.UniqueViolationKind;
import com.echofeed.account.enums.UserRole;
import com.echofeed.account.manager.UserProfileCacheManager;
import com.echofeed.account.mapper.SpaceMapper;
import com.echofeed.account.mapper.UserSpaceMapper;
import com.echofeed.account.vo.SpaceMembershipVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 空间/圈子 CRUD、加入/退出成员管理及内部用户归属空间查询服务。
 */
@Slf4j
@Service
@Validated
@RequiredArgsConstructor
public class SpaceService {

    private final SpaceMapper spaceMapper;
    private final UserSpaceMapper userSpaceMapper;
    private final UserProfileCacheManager cacheManager;
    private final IdGenerator idGenerator;
    private final SpaceConverter spaceConverter;
    private final InternalTokenValidator internalTokenValidator;

    /**
     * 分页查询空间列表（非管理员仅展示公开且启用空间，管理员可按 visibility 过滤；复用 MyBatis-Plus 分页插件）。
     */
    public SpacePageResponse listSpaces(String callerRole, int page, int pageSize, String visibility, String keyword) {
        int safePage = Math.max(page, AccountConstants.DEFAULT_PAGE);
        int safePageSize = pageSize <= 0
                ? AccountConstants.DEFAULT_PAGE_SIZE
                : Math.min(pageSize, AccountConstants.MAX_PAGE_SIZE);

        LambdaQueryWrapper<SpaceEntity> wrapper = new LambdaQueryWrapper<>();
        if (UserRole.isAdmin(callerRole)) {
            String vis = trimOrEmpty(visibility);
            if (!vis.isEmpty()) {
                if (!SpaceVisibility.isValid(vis)) {
                    throw BusinessException.badRequest("visibility 仅支持 public 或 private");
                }
                wrapper.eq(SpaceEntity::getVisibility, vis);
            }
        } else {
            wrapper.eq(SpaceEntity::getVisibility, SpaceVisibility.PUBLIC.getCode())
                    .eq(SpaceEntity::getStatus, SpaceStatus.ACTIVE.getCode());
        }

        String trimmedKeyword = trimOrEmpty(keyword);
        if (!trimmedKeyword.isEmpty()) {
            String escapedPattern = "%" + escapeLikeKeyword(trimmedKeyword.toLowerCase(Locale.ROOT)) + "%";
            wrapper.apply("(LOWER(name) LIKE {0} ESCAPE '\\' OR LOWER(slug) LIKE {0} ESCAPE '\\')", escapedPattern);
        }

        wrapper.orderByDesc(SpaceEntity::getCreatedAt)
                .orderByAsc(SpaceEntity::getId);

        Page<SpaceEntity> pageResult = spaceMapper.selectPage(new Page<>(safePage, safePageSize), wrapper);
        List<SpaceEntity> records = pageResult.getRecords() != null ? pageResult.getRecords() : Collections.emptyList();
        return new SpacePageResponse(
                spaceConverter.toSpaceInfoList(records),
                pageResult.getTotal(),
                safePage,
                safePageSize
        );
    }

    /**
     * 创建新空间并在同一事务内将创建者设为 owner，事务提交后清理创建者资料缓存。
     */
    @Transactional(rollbackFor = Exception.class)
    public SpaceInfoDTO createSpace(long creatorId, @Valid @NotNull(message = "请求体不能为空") CreateSpaceRequest input) {
        if (creatorId <= 0L) {
            throw BusinessException.unauthorized("未登录");
        }

        String name = input.getName().trim();
        String slug = input.getSlug().trim().toLowerCase(Locale.ROOT);
        String desc = trimOrEmpty(input.getDescription());
        String avatar = trimOrEmpty(input.getAvatarUrl());
        String rawVis = trimOrEmpty(input.getVisibility());
        String visibility = rawVis.isEmpty() ? SpaceVisibility.PUBLIC.getCode() : rawVis;

        long spaceId = idGenerator.nextId(AccountConstants.BIZ_TAG_SPACE);
        long relId = idGenerator.nextId(AccountConstants.BIZ_TAG_USER_SPACE);

        SpaceEntity space = SpaceEntity.builder()
                .id(spaceId)
                .name(name)
                .slug(slug)
                .description(desc)
                .avatarUrl(avatar)
                .visibility(visibility)
                .status(SpaceStatus.ACTIVE.getCode())
                .build();

        UserSpaceEntity ownerMembership = UserSpaceEntity.builder()
                .id(relId)
                .userId(creatorId)
                .spaceId(spaceId)
                .memberRole(SpaceMemberRole.OWNER.getCode())
                .joinedAt(Instant.now())
                .build();

        try {
            spaceMapper.insert(space);
            userSpaceMapper.insert(ownerMembership);
        } catch (RuntimeException ex) {
            throw UniqueViolationKind.translateSpaceViolation(ex);
        }

        // 严禁在事务体内执行缓存清理，提交后再失效用户资料缓存
        cacheManager.evictProfileAfterCommit(creatorId, "创建空间后清除用户资料缓存失败");
        return spaceConverter.toSpaceInfo(space);
    }

    /**
     * 对外查询单个空间详情（兼容内部服务携带 {@code X-Internal-Token} 访问可选鉴权路径）。
     */
    public SpaceInfoDTO getSpace(long spaceId, long viewerId, String viewerRole, String internalToken) {
        boolean internalCaller = internalTokenValidator != null && internalTokenValidator.isValidToken(internalToken);
        return getSpace(spaceId, viewerId, viewerRole, internalCaller);
    }

    /**
     * 获取单个空间详情（私密空间仅成员、管理员或合法内部服务可见，已停用空间仅管理员或内部服务可见）。
     */
    public SpaceInfoDTO getSpace(long spaceId, long viewerId, String viewerRole, boolean internalCaller) {
        if (spaceId <= 0L) {
            throw BusinessException.badRequest("无效的空间 ID");
        }

        SpaceEntity space = spaceMapper.selectById(spaceId);
        if (space == null) {
            throw BusinessException.notFound("空间不存在");
        }

        boolean privileged = internalCaller || UserRole.isAdmin(viewerRole);
        if (!privileged) {
            if (!SpaceStatus.isActive(space.getStatus())) {
                throw BusinessException.notFound("空间不存在或已停用");
            }
            if (SpaceVisibility.isPrivate(space.getVisibility())) {
                if (viewerId <= 0L) {
                    throw BusinessException.forbidden("私密空间需要登录并成为成员后访问");
                }
                if (findMembership(viewerId, spaceId) == null) {
                    throw BusinessException.forbidden("无权查看该私密空间");
                }
            }
        }
        return spaceConverter.toSpaceInfo(space);
    }

    /**
     * 内部查询单个空间详情（不受公开/停用过滤限制）。
     */
    public SpaceInfoDTO getSpaceInternal(long spaceId) {
        return getSpace(spaceId, 0L, UserRole.ADMIN.getCode(), true);
    }

    /**
     * 内部批量按空间 ID 查询详情（最多 200 个，保序去重）。
     */
    public List<SpaceInfoDTO> batchGetSpacesByIds(List<Long> spaceIds) {
        List<Long> dedup = UserService.dedupePositiveIds(spaceIds);
        if (dedup.isEmpty()) {
            return Collections.emptyList();
        }
        if (dedup.size() > AccountConstants.MAX_BATCH_QUERY_SIZE) {
            throw BusinessException.badRequest(
                    "单次批量查询最多支持 " + AccountConstants.MAX_BATCH_QUERY_SIZE + " 个空间 ID");
        }

        List<SpaceEntity> entities = spaceMapper.selectByIds(dedup);
        Map<Long, SpaceInfoDTO> byId = new LinkedHashMap<>(entities != null ? entities.size() : 0);
        if (entities != null) {
            for (SpaceEntity entity : entities) {
                byId.put(entity.getId(), spaceConverter.toSpaceInfo(entity));
            }
        }

        List<SpaceInfoDTO> ordered = new ArrayList<>(byId.size());
        for (Long id : dedup) {
            SpaceInfoDTO info = byId.get(id);
            if (info != null) {
                ordered.add(info);
            }
        }
        return ordered;
    }

    /**
     * 更新空间属性（仅平台管理员或该空间的 owner/moderator 可操作）。
     */
    @Transactional(rollbackFor = Exception.class)
    public SpaceInfoDTO updateSpace(
            long spaceId,
            long actorId,
            String actorRole,
            @Valid @NotNull(message = "请求体不能为空") UpdateSpaceRequest input
    ) {
        if (spaceId <= 0L) {
            throw BusinessException.badRequest("无效的空间 ID");
        }
        if (actorId <= 0L) {
            throw BusinessException.unauthorized("未登录");
        }

        SpaceEntity space = spaceMapper.selectById(spaceId);
        if (space == null) {
            throw BusinessException.notFound("空间不存在");
        }

        if (!UserRole.isAdmin(actorRole)) {
            UserSpaceEntity membership = findMembership(actorId, spaceId);
            if (membership == null || !SpaceMemberRole.canManage(membership.getMemberRole())) {
                throw BusinessException.forbidden("仅空间管理员或版主可修改空间信息");
            }
        }

        String name = input.getName() != null ? input.getName().trim() : null;
        String description = input.getDescription() != null ? input.getDescription().trim() : null;
        String avatarUrl = input.getAvatarUrl() != null ? input.getAvatarUrl().trim() : null;
        String visibility = input.getVisibility() != null ? input.getVisibility().trim() : null;
        Short status = input.getStatus();

        if (name != null || description != null || avatarUrl != null || visibility != null || status != null) {
            LambdaUpdateWrapper<SpaceEntity> wrapper = new LambdaUpdateWrapper<SpaceEntity>()
                    .eq(SpaceEntity::getId, spaceId);
            if (name != null) {
                wrapper.set(SpaceEntity::getName, name);
            }
            if (description != null) {
                wrapper.set(SpaceEntity::getDescription, description);
            }
            if (avatarUrl != null) {
                wrapper.set(SpaceEntity::getAvatarUrl, avatarUrl);
            }
            if (visibility != null) {
                wrapper.set(SpaceEntity::getVisibility, visibility);
            }
            if (status != null) {
                wrapper.set(SpaceEntity::getStatus, status);
            }
            int updated = spaceMapper.update(new SpaceEntity(), wrapper);
            if (updated == 0) {
                throw BusinessException.notFound("空间不存在");
            }
            space = spaceMapper.selectById(spaceId);
            if (space == null) {
                throw BusinessException.notFound("空间不存在");
            }
        }

        return spaceConverter.toSpaceInfo(space);
    }

    /**
     * 加入公开启用空间（重复加入幂等返回 already_joined=true，事务提交后失效用户资料缓存）。
     */
    @Transactional(rollbackFor = Exception.class)
    public SpaceMembershipVO joinSpace(long userId, long spaceId, String userRole) {
        if (userId <= 0L) {
            throw BusinessException.unauthorized("未登录");
        }
        if (spaceId <= 0L) {
            throw BusinessException.badRequest("无效的空间 ID");
        }

        SpaceEntity space = spaceMapper.selectById(spaceId);
        if (space == null) {
            throw BusinessException.notFound("空间不存在");
        }
        if (!SpaceStatus.isActive(space.getStatus())) {
            throw BusinessException.forbidden("空间已停用，无法加入");
        }
        if (!SpaceVisibility.isPublic(space.getVisibility()) && !UserRole.isAdmin(userRole)) {
            throw BusinessException.forbidden("私密空间不可自助加入");
        }

        UserSpaceEntity existing = findMembership(userId, spaceId);
        if (existing != null) {
            return spaceConverter.toSpaceMembershipVO(existing, true);
        }

        long relId = idGenerator.nextId(AccountConstants.BIZ_TAG_USER_SPACE);
        UserSpaceEntity membership = UserSpaceEntity.builder()
                .id(relId)
                .userId(userId)
                .spaceId(spaceId)
                .memberRole(SpaceMemberRole.MEMBER.getCode())
                .joinedAt(Instant.now())
                .build();

        try {
            userSpaceMapper.insert(membership);
        } catch (RuntimeException ex) {
            if (UniqueViolationKind.classify(ex) == UniqueViolationKind.DUPLICATE_MEMBERSHIP) {
                return spaceConverter.toSpaceMembershipVO(membership, true);
            }
            throw ex;
        }

        cacheManager.evictProfileAfterCommit(userId, "加入空间后清除用户资料缓存失败");
        return spaceConverter.toSpaceMembershipVO(membership, false);
    }

    /**
     * 退出指定空间，并在事务提交后失效用户资料缓存。
     */
    @Transactional(rollbackFor = Exception.class)
    public void leaveSpace(long userId, long spaceId) {
        if (userId <= 0L) {
            throw BusinessException.unauthorized("未登录");
        }
        if (spaceId <= 0L) {
            throw BusinessException.badRequest("无效的空间 ID");
        }

        if (spaceMapper.selectById(spaceId) == null) {
            throw BusinessException.notFound("空间不存在");
        }

        int removed = userSpaceMapper.delete(new LambdaQueryWrapper<UserSpaceEntity>()
                .eq(UserSpaceEntity::getUserId, userId)
                .eq(UserSpaceEntity::getSpaceId, spaceId));
        if (removed == 0) {
            throw BusinessException.notFound("您尚未加入该空间");
        }
        cacheManager.evictProfileAfterCommit(userId, "退出空间后清除用户资料缓存失败");
    }

    /**
     * 查询单个用户所属的全部有效空间列表。
     */
    public List<UserSpaceMembershipDTO> getUserSpaces(long userId) {
        if (userId <= 0L) {
            throw BusinessException.badRequest("无效的用户 ID");
        }
        List<UserSpaceDetailRow> rows = userSpaceMapper.listUserSpaces(userId);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        return spaceConverter.toUserSpaceMembershipList(rows);
    }

    /**
     * 批量查询多个用户所属的有效空间映射（所有合法去重用户 ID 均在结果 Map 中占键）。
     */
    public Map<Long, List<UserSpaceMembershipDTO>> getSpacesByUserIds(List<Long> userIds) {
        List<Long> dedup = UserService.dedupePositiveIds(userIds);
        if (dedup.isEmpty()) {
            return Collections.emptyMap();
        }
        if (dedup.size() > AccountConstants.MAX_BATCH_QUERY_SIZE) {
            throw BusinessException.badRequest(
                    "单次批量查询最多支持 " + AccountConstants.MAX_BATCH_QUERY_SIZE + " 个用户 ID");
        }

        Map<Long, List<UserSpaceMembershipDTO>> grouped = new LinkedHashMap<>(dedup.size());
        for (Long uid : dedup) {
            grouped.put(uid, new ArrayList<>());
        }

        List<UserSpaceDetailRow> rows = userSpaceMapper.listSpacesByUserIds(dedup);
        if (rows != null) {
            for (UserSpaceDetailRow row : rows) {
                List<UserSpaceMembershipDTO> bucket = grouped.get(row.getUserId());
                if (bucket != null) {
                    bucket.add(spaceConverter.toUserSpaceMembership(row));
                }
            }
        }
        return grouped;
    }

    private UserSpaceEntity findMembership(long userId, long spaceId) {
        return userSpaceMapper.selectOne(new LambdaQueryWrapper<UserSpaceEntity>()
                .eq(UserSpaceEntity::getUserId, userId)
                .eq(UserSpaceEntity::getSpaceId, spaceId)
                .last("LIMIT 1"));
    }

    private static String escapeLikeKeyword(String keyword) {
        return keyword
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static String trimOrEmpty(String value) {
        return value != null ? value.trim() : "";
    }
}
