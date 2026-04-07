package com.echofeed.post.enums;

import com.echofeed.post.constant.PostConstants;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 帖子生命周期状态枚举（对应 PG {@code posts.status}）。
 */
@Getter
@RequiredArgsConstructor
public enum PostStatus {

    PUBLISHED(1, "已发布"),
    UNPUBLISHED(2, "已下架"),
    SCHEDULED_PENDING(3, "定时待发布"),
    SCHEDULED_FAILED(4, "定时发布失败");

    private final int code;
    private final String label;

    public short shortCode() {
        return (short) code;
    }

    public static int toShelfStatus(int postStatus) {
        return postStatus == PUBLISHED.code ? PostConstants.SHELF_STATUS_ON : PostConstants.SHELF_STATUS_OFF;
    }

    public static PostStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (PostStatus value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return null;
    }
}
