package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 通用事件 Outbox 投递状态枚举（对应 {@code event_outbox.status}）。
 */
@Getter
@RequiredArgsConstructor
public enum OutboxStatus {

    PENDING(0, "待发送"),
    SUCCESS(1, "发送成功"),
    FAILED(2, "发送失败");

    private final int code;
    private final String description;
}
