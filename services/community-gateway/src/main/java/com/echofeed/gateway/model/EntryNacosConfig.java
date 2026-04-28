package com.echofeed.gateway.model;

import java.util.List;

/**
 * 来自 Nacos 动态配置的社区入口配置输入模型。
 */
public record EntryNacosConfig(
        boolean enabled,
        String title,
        List<Long> spaceWhitelistIds,
        long newTagOnlineStartUnix,
        long newTagGlobalOfflineUnix
) {
}
