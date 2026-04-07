package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 投稿线索状态枚举（对应 {@code clues.status}，支持单向状态机校验）。
 */
@Getter
@RequiredArgsConstructor
public enum ClueStatus {

    PENDING(1, "待跟进"),
    CONTACTED(2, "已联系"),
    ADOPTED(3, "已采纳"),
    REJECTED(4, "已驳回");

    private final int code;
    private final String description;

    public static ClueStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (ClueStatus value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return null;
    }

    public static boolean isValid(Integer code) {
        return fromCode(code) != null;
    }

    /**
     * 判断线索状态是否允许从 {@code from} 迁移到 {@code to}。
     */
    public static boolean canTransition(int from, int to) {
        if (from == to) {
            return true;
        }
        if (from == ADOPTED.code || from == REJECTED.code) {
            return false;
        }
        if (from == PENDING.code) {
            return to == CONTACTED.code;
        }
        if (from == CONTACTED.code) {
            return to == ADOPTED.code || to == REJECTED.code;
        }
        return false;
    }
}
