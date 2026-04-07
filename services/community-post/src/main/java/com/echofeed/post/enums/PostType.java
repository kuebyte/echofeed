package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 帖子类型枚举（对应 PG {@code posts.post_type}）。
 */
@Getter
@RequiredArgsConstructor
public enum PostType {

    IMAGE(1, "图文帖"),
    TEXT(2, "文字帖"),
    VIDEO(3, "视频帖");

    private final int code;
    private final String label;

    public static boolean isValid(int code) {
        return code == IMAGE.code || code == TEXT.code || code == VIDEO.code;
    }

    public static PostType fromCode(int code) {
        for (PostType value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return null;
    }
}
