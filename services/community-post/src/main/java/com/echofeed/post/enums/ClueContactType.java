package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 线索联系方式类型枚举（对应 {@code clues.contact_type}）。
 */
@Getter
@RequiredArgsConstructor
public enum ClueContactType {

    PHONE(1, "手机号"),
    WECHAT(2, "微信号");

    private final int code;
    private final String description;

    public static boolean isValid(Integer code) {
        return code != null && (code == PHONE.code || code == WECHAT.code);
    }
}
