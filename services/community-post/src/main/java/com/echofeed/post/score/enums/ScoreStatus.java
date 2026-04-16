package com.echofeed.post.score.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 内容在单个积分来源下的状态枚举，严格对应 {@code tbl_score_content_state.status}。
 */
@Getter
@RequiredArgsConstructor
public enum ScoreStatus {

    /**
     * 已授予积分（1）
     */
    GRANTED((short) 1),

    /**
     * 已因下架/隐藏/失效撤回（2，可恢复）
     */
    REVOKED((short) 2),

    /**
     * 已因内容删除终结（3，终态不可逆）
     */
    DELETED((short) 3);

    private final short code;

    /**
     * 按整数编码解析状态，未知编码返回 null。
     */
    public static ScoreStatus fromCode(int code) {
        for (ScoreStatus value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return null;
    }
}
