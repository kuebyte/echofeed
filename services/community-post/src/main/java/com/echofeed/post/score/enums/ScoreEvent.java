package com.echofeed.post.score.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 积分账本流水事件枚举，严格对应 {@code tbl_score_ledger.event} 编码与对外事件码。
 */
@Getter
@RequiredArgsConstructor
public enum ScoreEvent {

    /**
     * 首次授予（1）
     */
    GRANT((short) 1, "GRANT"),

    /**
     * 下架或失效撤回（2）
     */
    OFFLINE_REVOKE((short) 2, "OFFLINE_REVOKE"),

    /**
     * 重新上架恢复（3）
     */
    ONLINE_RESTORE((short) 3, "ONLINE_RESTORE"),

    /**
     * 删除撤回终结（4）
     */
    DELETE_REVOKE((short) 4, "DELETE_REVOKE");

    private final short code;
    private final String eventCode;

    /**
     * 按整数编码解析账本事件，未知编码返回 null。
     */
    public static ScoreEvent fromCode(int code) {
        for (ScoreEvent value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return null;
    }

    /**
     * 按整数编码返回对外事件码（未知编码返回空串）。
     */
    public static String eventCode(int code) {
        ScoreEvent event = fromCode(code);
        return event != null ? event.eventCode : "";
    }
}
