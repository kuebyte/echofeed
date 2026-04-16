package com.echofeed.post.score.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 计分内容类型枚举，严格对应数据库 {@code content_type} 列编码。
 */
@Getter
@RequiredArgsConstructor
public enum ScoreContentType {

    /**
     * 帖子内容（编码 1）
     */
    POST((short) 1, "POST"),

    /**
     * 评论内容（编码 2）
     */
    COMMENT((short) 2, "COMMENT");

    private final short code;
    private final String label;

    /**
     * 按整数编码解析内容类型，未知编码返回 null。
     */
    public static ScoreContentType fromCode(int code) {
        for (ScoreContentType value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return null;
    }
}
