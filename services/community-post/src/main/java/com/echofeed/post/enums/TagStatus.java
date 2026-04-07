package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 标签状态枚举（对应 {@code tags.status}）。
 */
@Getter
@RequiredArgsConstructor
public enum TagStatus {

    ENABLED(1, "启用"),
    DISABLED(2, "停用");

    private final int code;
    private final String description;

    public static boolean isValid(Integer code) {
        return code != null && (code == ENABLED.code || code == DISABLED.code);
    }
}
