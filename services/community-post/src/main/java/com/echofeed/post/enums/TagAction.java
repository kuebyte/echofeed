package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 标签状态变更操作枚举。
 */
@Getter
@RequiredArgsConstructor
public enum TagAction {

    ENABLE("enable"),
    DISABLE("disable"),
    DELETE("delete");

    private final String code;

    public static TagAction fromCode(String code) {
        if (code == null) {
            return null;
        }
        String trimmed = code.trim();
        for (TagAction value : values()) {
            if (value.code.equals(trimmed)) {
                return value;
            }
        }
        return null;
    }

    public static boolean isValid(String code) {
        return fromCode(code) != null;
    }
}
