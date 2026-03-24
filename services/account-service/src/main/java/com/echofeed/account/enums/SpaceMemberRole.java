package com.echofeed.account.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 用户在空间内的成员角色枚举（对应 user_spaces.member_role 列）。
 */
@Getter
@RequiredArgsConstructor
public enum SpaceMemberRole {

    /**
     * 空间创建者 / 所有者
     */
    OWNER("owner"),

    /**
     * 空间版主 / 管理员
     */
    MODERATOR("moderator"),

    /**
     * 普通成员
     */
    MEMBER("member");

    private final String code;

    /**
     * 判断给定空间成员角色是否具备空间属性管理权限（owner 或 moderator）。
     */
    public static boolean canManage(String memberRole) {
        return OWNER.code.equals(memberRole) || MODERATOR.code.equals(memberRole);
    }
}
