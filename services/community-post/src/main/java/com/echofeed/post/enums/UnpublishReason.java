package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 管理端下架原因枚举。
 */
@Getter
@RequiredArgsConstructor
public enum UnpublishReason {

    CONTENT_VIOLATION("content_violation"),
    CONTENT_EXPIRED("content_expired"),
    OPERATION_ADJUST("operation_adjust"),
    OTHER("other");

    private final String code;

    public static boolean isValid(String raw) {
        if (raw == null) {
            return false;
        }
        for (UnpublishReason reason : values()) {
            if (reason.code.equals(raw)) {
                return true;
            }
        }
        return false;
    }
}
