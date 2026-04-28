package com.echofeed.gateway.constant;

/**
 * 社区网关 Redis Key 前缀与后缀常量（严格对齐存量 StringCodec 键结构）。
 */
public final class GatewayRedisKeyConstants {

    private GatewayRedisKeyConstants() {
    }

    /**
     * 倒排索引 Redis Key 前缀（拼接场景名，如 discover / featured）
     */
    public static final String KEY_PREFIX_INVERTED = "community:feed:inverted:";

    /**
     * 单帖正排 Hash 前缀
     */
    public static final String KEY_PREFIX_POST = "community:post:";

    /**
     * 用户-帖子累计曝光计数 Hash 前缀
     */
    public static final String KEY_PREFIX_POST_EXPOSURE = "community:post:exposure:";

    /**
     * 用户已点击帖子集合前缀
     */
    public static final String KEY_PREFIX_POST_CLICK = "community:post:click:";

    /**
     * 单次 Feed 刷取会话已曝光去重 Hash 前缀
     */
    public static final String KEY_PREFIX_SESSION = "community:feed:session:";

    /**
     * 用户维度状态键前缀
     */
    public static final String KEY_PREFIX_USER = "community:user:";

    /**
     * 用户社区入口点击记录 Hash 后缀
     */
    public static final String KEY_SUFFIX_COMMUNITY_CLICK = ":community_clicked";

    /**
     * 用户当日指定场景累计浏览时长（秒）键前缀
     */
    public static final String KEY_PREFIX_BROWSE_DURATION = "community:browse_duration:";

    /**
     * 用户当日指定场景浏览时长最后更新时间戳键前缀
     */
    public static final String KEY_PREFIX_BROWSE_DURATION_TS = "community:browse_duration_ts:";

    /**
     * 网关精选频道用户点赞分钟限流键前缀
     */
    public static final String KEY_PREFIX_LIKE_RATE_LIMIT = "community:gateway:like:limit:";
}
