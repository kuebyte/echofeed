package com.echofeed.post.constant;

/**
 * Feed 倒排与正排 Redis 键名约定及外置 Lua 脚本路径（与 {@code community-pool} 共享键空间）。
 */
public final class FeedRedisKeys {

    /**
     * 原子切换倒排临时索引并清除 TTL 的外置 Lua 脚本路径
     */
    public static final String LUA_FEED_RENAME_PERSIST = "lua/feed_rename_persist.lua";

    private FeedRedisKeys() {
    }

    public static String invertedKey(String pattern, String scene) {
        String pat = (pattern != null && !pattern.isBlank()) ? pattern : "community:feed:inverted:%s";
        return String.format(pat, scene);
    }

    public static String tmpInvertedKey(String pattern, String scene, String runId) {
        return invertedKey(pattern, scene) + ":tmp:" + runId;
    }

    public static String postHashKey(String pattern, long postId) {
        String pat = (pattern != null && !pattern.isBlank()) ? pattern : "community:post:%d";
        return String.format(pat, postId);
    }

    public static String rebuildLockKey(String scene) {
        return "community:rebuild:lock:" + scene;
    }
}
