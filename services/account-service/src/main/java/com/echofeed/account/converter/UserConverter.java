package com.echofeed.account.converter;

import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import com.echofeed.account.entity.UserEntity;
import com.echofeed.account.enums.UserRole;
import com.echofeed.account.enums.UserStatus;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.Named;

/**
 * 用户实体与共享契约 DTO 之间的 MapStruct 编译期转换器。
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface UserConverter {

    /**
     * 将用户持久化实体与主空间 ID 转换为标准 {@link UserInfoDTO}。
     */
    @Mapping(target = "userId", source = "entity.id")
    @Mapping(target = "username", source = "entity.username")
    @Mapping(target = "email", source = "entity.email", qualifiedByName = "normalizeEmail")
    @Mapping(target = "nickname", source = "entity.nickname", qualifiedByName = "defaultString")
    @Mapping(target = "avatarUrl", source = "entity.avatarUrl", qualifiedByName = "defaultString")
    @Mapping(target = "bio", source = "entity.bio", qualifiedByName = "defaultString")
    @Mapping(target = "role", source = "entity.role", qualifiedByName = "defaultRole")
    @Mapping(target = "status", source = "entity.status", qualifiedByName = "defaultStatus")
    @Mapping(target = "primarySpaceId", expression = "java(Math.max(primarySpaceId, 0L))")
    @Mapping(target = "createdAt", source = "entity.createdAt")
    @Mapping(target = "updatedAt", source = "entity.updatedAt")
    UserInfoDTO toUserInfo(UserEntity entity, long primarySpaceId);

    /**
     * 复制用户资料并脱敏置空邮箱字段（用于非本人且非管理员的公开资料访问）。
     */
    @Mapping(target = "email", expression = "java(null)")
    UserInfoDTO copyWithoutEmail(UserInfoDTO source);

    /**
     * 将完整用户资料投影为实时 Token 校验结果 {@link VerifyTokenResultDTO}。
     */
    @Mapping(target = "avatarUrl", source = "avatarUrl", qualifiedByName = "defaultString")
    @Mapping(target = "primarySpaceId", source = "primarySpaceId", qualifiedByName = "defaultSpaceId")
    VerifyTokenResultDTO toVerifyTokenResult(UserInfoDTO profile);

    /**
     * 将空白邮箱归一化为 null，避免对外输出空字符串邮箱。
     */
    @Named("normalizeEmail")
    default String normalizeEmail(String email) {
        return (email != null && !email.isBlank()) ? email : null;
    }

    /**
     * 将可空字符串兜底为空串，保证对外协议字段稳定非空。
     */
    @Named("defaultString")
    default String defaultString(String value) {
        return value != null ? value : "";
    }

    /**
     * 缺省用户角色回退为普通用户。
     */
    @Named("defaultRole")
    default String defaultRole(String role) {
        return role != null ? role : UserRole.USER.getCode();
    }

    /**
     * 缺省用户状态回退为正常可用态。
     */
    @Named("defaultStatus")
    default Short defaultStatus(Short status) {
        return status != null ? status : UserStatus.ACTIVE.getCode();
    }

    /**
     * 缺省主空间 ID 回退为 0。
     */
    @Named("defaultSpaceId")
    default Long defaultSpaceId(Long spaceId) {
        return spaceId != null ? spaceId : 0L;
    }
}
