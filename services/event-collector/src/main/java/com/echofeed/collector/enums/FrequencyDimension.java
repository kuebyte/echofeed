package com.echofeed.collector.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 频控统计维度枚举，区分用户（UID）与设备（DeviceID）两套独立 Redis ZSET 键空间。
 */
@Getter
@RequiredArgsConstructor
public enum FrequencyDimension {

    /**
     * 用户维度：仅统计经 JWT 验签确认的真实用户 ID
     */
    UID("uid"),

    /**
     * 设备维度：统计设备唯一标识原值
     */
    DEVICE_ID("device_id");

    private final String value;
}
