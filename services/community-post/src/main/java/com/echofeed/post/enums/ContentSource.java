package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 内容来源枚举（对应 PG {@code posts.content_source} 与 {@code post_submission_clues.content_source}）。
 */
@Getter
@RequiredArgsConstructor
public enum ContentSource {

    CREATOR(1, "创作者"),
    MEMBER(2, "成员"),
    OFFICIAL(3, "官方运营");

    private final int code;
    private final String label;

    public short shortCode() {
        return (short) code;
    }

    public static boolean isValid(int code) {
        return code == CREATOR.code || code == MEMBER.code || code == OFFICIAL.code;
    }
}
