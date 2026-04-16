package com.echofeed.post.score.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.List;

/**
 * 贡献积分来源与固定规则枚举（固定 4 类），内聚数据库编码、对外规则码、归属内容类型、分值与精选标记。
 */
@Getter
@RequiredArgsConstructor
public enum ScoreSource {

    /**
     * 帖子基础分（+10）
     */
    POST_BASE((short) 1, "POST_BASE", ScoreContentType.POST, 10, "发布帖子", false),

    /**
     * 帖子精选分（+20）
     */
    POST_FEATURED((short) 2, "POST_FEATURED", ScoreContentType.POST, 20, "帖子被精选", true),

    /**
     * 评论基础分（+2）
     */
    COMMENT_BASE((short) 3, "COMMENT_BASE", ScoreContentType.COMMENT, 2, "发表评论", false),

    /**
     * 评论精选分（+8）
     */
    COMMENT_FEATURED((short) 4, "COMMENT_FEATURED", ScoreContentType.COMMENT, 8, "评论被精选", true);

    private static final List<ScoreSource> POST_SOURCES = List.of(POST_BASE, POST_FEATURED);
    private static final List<ScoreSource> COMMENT_SOURCES = List.of(COMMENT_BASE, COMMENT_FEATURED);

    private final short code;
    private final String ruleCode;
    private final ScoreContentType contentType;
    private final int points;
    private final String ruleName;
    private final boolean featured;

    /**
     * 按整数编码解析积分来源，未知编码返回 null。
     */
    public static ScoreSource fromCode(int code) {
        for (ScoreSource value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return null;
    }

    /**
     * 按整数编码返回对外规则码（未知编码返回空串）。
     */
    public static String sourceCode(int code) {
        ScoreSource source = fromCode(code);
        return source != null ? source.ruleCode : "";
    }

    /**
     * 返回指定内容类型对应的全部积分来源。
     */
    public static List<ScoreSource> sourcesOf(ScoreContentType type) {
        if (type == ScoreContentType.POST) {
            return POST_SOURCES;
        }
        if (type == ScoreContentType.COMMENT) {
            return COMMENT_SOURCES;
        }
        return List.of();
    }
}
