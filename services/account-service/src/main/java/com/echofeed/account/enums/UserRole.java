package com.echofeed.account.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 用户 RBAC 角色枚举。
 */
@Getter
@RequiredArgsConstructor
public enum UserRole {

    /**
     * 普通注册用户
     */
    USER("user"),

    /**
     * 社区创作者
     */
    CREATOR("creator"),

    /**
     * 平台管理员
     */
    ADMIN("admin");

    private final String code;

    /**
     * 判断给定角色编码是否为平台管理员。
     */
    public static boolean isAdmin(String role) {
        return ADMIN.code.equals(role);
    }
}
