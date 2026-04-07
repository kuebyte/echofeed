package com.echofeed.post.constant;

/**
 * 帖子缓存、点赞集合与分布式锁 Redis 键前缀及外置 Lua 脚本路径常量。
 */
public final class PostRedisKeys {

    private PostRedisKeys() {
    }

    /**
     * 帖子详情缓存键前缀（完整键：{@code community:post:detail:{id}}）
     */
    public static final String DETAIL_KEY_PREFIX = "community:post:detail:";

    /**
     * 用户点赞集合缓存键前缀（完整键：{@code community:user:like:{uid}}，含 {@code "0"} 哨兵成员）
     */
    public static final String USER_LIKE_KEY_PREFIX = "community:user:like:";

    /**
     * 帖子点赞频率限制键前缀
     */
    public static final String LIKE_RATE_LIMIT_PREFIX = "community:post:like:limit:";

    /**
     * 通用补偿发件箱分布式锁键
     */
    public static final String FALLBACK_OUTBOX_LOCK_KEY = "community:outbox:fallback:lock";

    /**
     * 用户点赞集合防穿透空集哨兵成员值
     */
    public static final String USER_LIKE_SENTINEL = "0";

    /**
     * 外置 Lua 脚本：条件追加点赞成员
     */
    public static final String LUA_USER_LIKE_CONDITIONAL_ADD = "lua/user_like_conditional_add.lua";

    /**
     * 外置 Lua 脚本：条件移除点赞成员
     */
    public static final String LUA_USER_LIKE_CONDITIONAL_REM = "lua/user_like_conditional_rem.lua";

    /**
     * 外置 Lua 脚本：原子预热用户点赞集合（含 "0" 哨兵与 TTL）
     */
    public static final String LUA_USER_LIKE_WARM_ATOMIC = "lua/user_like_warm_atomic.lua";

    /**
     * 外置 Lua 脚本：原子检查存在性并 SMISMEMBER 批量探测点赞状态
     */
    public static final String LUA_USER_LIKE_BATCH_CHECK = "lua/user_like_batch_check.lua";

    public static String detailKey(long postId) {
        return DETAIL_KEY_PREFIX + postId;
    }

    public static String userLikeKey(long userId) {
        return USER_LIKE_KEY_PREFIX + userId;
    }

    public static String likeRateLimitKey(long userId) {
        return LIKE_RATE_LIMIT_PREFIX + userId;
    }
}
