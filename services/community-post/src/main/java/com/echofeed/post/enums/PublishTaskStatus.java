package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 预约定时发布任务状态枚举（对应 {@code tbl_post_publish_tasks.status}）。
 */
@Getter
@RequiredArgsConstructor
public enum PublishTaskStatus {

    PENDING(1, "待执行"),
    RETRYING(2, "重试中"),
    SUCCEEDED(3, "已成功"),
    FAILED(4, "已失败"),
    CANCELLED(5, "已取消"),
    STALE(6, "已过期淘汰");

    private final int code;
    private final String description;

    public boolean isActive() {
        return this == PENDING || this == RETRYING;
    }

    public static boolean isActive(Integer code) {
        return code != null && (code == PENDING.code || code == RETRYING.code);
    }

    public static PublishTaskStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (PublishTaskStatus value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return null;
    }
}
