package com.echofeed.account.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 空间/圈子启停状态枚举（对应 spaces.status 列）。
 */
@Getter
@RequiredArgsConstructor
public enum SpaceStatus {

    /**
     * 已停用
     */
    DISABLED((short) 0),

    /**
     * 正常启用
     */
    ACTIVE((short) 1);

    private final short code;

    /**
     * 判断给定状态值是否为正常启用态。
     */
    public static boolean isActive(Short status) {
        return status != null && status == ACTIVE.code;
    }

    /**
     * 判断给定状态值是否为合法枚举值（0 或 1）。
     */
    public static boolean isValid(Short status) {
        return status != null && (status == DISABLED.code || status == ACTIVE.code);
    }
}
