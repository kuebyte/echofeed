package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Locale;

/**
 * 帖子发布模式枚举（立即发布 / 定时发布 / 草稿）。
 */
@Getter
@RequiredArgsConstructor
public enum PublishMode {

    IMMEDIATE("immediate"),
    SCHEDULED("scheduled"),
    DRAFT("draft");

    private final String code;

    public static PublishMode fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return IMMEDIATE;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (PublishMode mode : values()) {
            if (mode.code.equals(normalized)) {
                return mode;
            }
        }
        return null;
    }
}
