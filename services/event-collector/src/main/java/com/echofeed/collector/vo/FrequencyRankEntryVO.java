package com.echofeed.collector.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 分钟级频控榜单单条排行记录 VO。
 *
 * @param id           UID 榜单为十进制用户 ID 字符串；Device 榜单为设备标识原值
 * @param requestCount 该北京时间自然分钟内累计上报事件数
 */
public record FrequencyRankEntryVO(
        @JsonProperty("id") String id,
        @JsonProperty("request_count") long requestCount
) {
}
