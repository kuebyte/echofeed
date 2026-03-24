package com.echofeed.account.converter;

import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.account.entity.SpaceEntity;
import com.echofeed.account.entity.UserSpaceDetailRow;
import com.echofeed.account.entity.UserSpaceEntity;
import com.echofeed.account.enums.SpaceMemberRole;
import com.echofeed.account.enums.SpaceStatus;
import com.echofeed.account.enums.SpaceVisibility;
import com.echofeed.account.vo.SpaceMembershipVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.Named;

import java.util.List;

/**
 * 空间实体、成员联查行与共享契约 DTO/VO 之间的 MapStruct 编译期转换器。
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface SpaceConverter {

    /**
     * 将空间持久化实体转换为标准 {@link SpaceInfoDTO}。
     */
    @Mapping(target = "spaceId", source = "id")
    @Mapping(target = "name", source = "name", qualifiedByName = "defaultString")
    @Mapping(target = "slug", source = "slug", qualifiedByName = "defaultString")
    @Mapping(target = "description", source = "description", qualifiedByName = "defaultString")
    @Mapping(target = "avatarUrl", source = "avatarUrl", qualifiedByName = "defaultString")
    @Mapping(target = "visibility", source = "visibility", qualifiedByName = "defaultVisibility")
    @Mapping(target = "status", source = "status", qualifiedByName = "defaultStatus")
    SpaceInfoDTO toSpaceInfo(SpaceEntity entity);

    /**
     * 批量转换空间实体列表。
     */
    List<SpaceInfoDTO> toSpaceInfoList(List<SpaceEntity> entities);

    /**
     * 将用户空间联查投影行转换为标准 {@link UserSpaceMembershipDTO}。
     */
    @Mapping(target = "name", source = "name", qualifiedByName = "defaultString")
    @Mapping(target = "slug", source = "slug", qualifiedByName = "defaultString")
    @Mapping(target = "description", source = "description", qualifiedByName = "defaultString")
    @Mapping(target = "avatarUrl", source = "avatarUrl", qualifiedByName = "defaultString")
    @Mapping(target = "visibility", source = "visibility", qualifiedByName = "defaultVisibility")
    @Mapping(target = "status", source = "status", qualifiedByName = "defaultStatus")
    @Mapping(target = "memberRole", source = "memberRole", qualifiedByName = "defaultMemberRole")
    UserSpaceMembershipDTO toUserSpaceMembership(UserSpaceDetailRow row);

    /**
     * 批量转换用户空间联查投影行列表。
     */
    List<UserSpaceMembershipDTO> toUserSpaceMembershipList(List<UserSpaceDetailRow> rows);

    /**
     * 将空间成员实体转换为加入空间响应视图对象 {@link SpaceMembershipVO}。
     */
    @Mapping(target = "userId", source = "entity.userId")
    @Mapping(target = "spaceId", source = "entity.spaceId")
    @Mapping(target = "memberRole", source = "entity.memberRole", qualifiedByName = "defaultMemberRole")
    @Mapping(target = "joinedAt", source = "entity.joinedAt")
    @Mapping(target = "alreadyJoined", source = "alreadyJoined")
    SpaceMembershipVO toSpaceMembershipVO(UserSpaceEntity entity, boolean alreadyJoined);

    /**
     * 将可空字符串兜底为空串。
     */
    @Named("defaultString")
    default String defaultString(String value) {
        return value != null ? value : "";
    }

    /**
     * 缺省空间可见性回退为公开。
     */
    @Named("defaultVisibility")
    default String defaultVisibility(String visibility) {
        return visibility != null ? visibility : SpaceVisibility.PUBLIC.getCode();
    }

    /**
     * 缺省空间状态回退为正常启用态。
     */
    @Named("defaultStatus")
    default Short defaultStatus(Short status) {
        return status != null ? status : SpaceStatus.ACTIVE.getCode();
    }

    /**
     * 缺省空间成员角色回退为普通成员。
     */
    @Named("defaultMemberRole")
    default String defaultMemberRole(String memberRole) {
        return memberRole != null ? memberRole : SpaceMemberRole.MEMBER.getCode();
    }
}
