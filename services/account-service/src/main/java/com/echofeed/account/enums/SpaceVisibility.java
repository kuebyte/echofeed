package com.echofeed.account.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 空间/圈子可见性枚举（对应 spaces.visibility 列）。
 */
@Getter
@RequiredArgsConstructor
public enum SpaceVisibility {

    /**
     * 公开空间（所有人可见、可自助加入）
     */
    PUBLIC("public"),

    /**
     * 私密空间（仅成员、管理员或合法内部服务可见）
     */
    PRIVATE("private");

    private final String code;

    /**
     * 判断给定编码是否为公开可见性。
     */
    public static boolean isPublic(String visibility) {
        return PUBLIC.code.equals(visibility);
    }

    /**
     * 判断给定编码是否为私密可见性。
     */
    public static boolean isPrivate(String visibility) {
        return PRIVATE.code.equals(visibility);
    }

    /**
     * 校验可见性编码是否合法（public 或 private）。
     */
    public static boolean isValid(String visibility) {
        return PUBLIC.code.equals(visibility) || PRIVATE.code.equals(visibility);
    }
}
