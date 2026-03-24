package com.echofeed.account.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 用户账号状态枚举（对应 users.status 列）。
 */
@Getter
@RequiredArgsConstructor
public enum UserStatus {

    /**
     * 账号正常可用
     */
    ACTIVE((short) 1),

    /**
     * 账号已被封禁
     */
    BANNED((short) 2);

    private final short code;

    /**
     * 判断给定状态值是否为正常可用态。
     */
    public static boolean isActive(Short status) {
        return status != null && status == ACTIVE.code;
    }
}
