package com.echofeed.pool.constant;

import java.util.List;

/**
 * 社区内容池 Redis Key 与正排 Hash 字段契约常量，供内容池、发布与网关服务统一共享。
 * <p>
 * 键空间约定：
 * <ol>
 *     <li>{@code community:feed:inverted:{scene}} —— 场景倒排 ZSET（member=post_id, score=publish_time）</li>
 *     <li>{@code community:post:{post_id}} —— 帖子正排 HASH（全量 / 轻量共用）</li>
 *     <li>{@code community:post:exposure:{user_id}} —— 用户曝光次数 HASH（field=post_id, value=累计次数）</li>
 *     <li>{@code community:post:click:{user_id}} —— 用户已读 HASH（field=post_id, value="1"）</li>
 *     <li>{@code community:post:view:{user_id}} —— 有效浏览永久去重 HASH（HSETNX）</li>
 *     <li>{@code community:post:finish:{user_id}} —— 完读/完播永久去重 HASH（HSETNX）</li>
 *     <li>{@code community:browse_duration:{scene}:{user_id}:{yyyyMMdd}} —— 当日场景浏览时长 STRING（秒）</li>
 *     <li>{@code community:browse_duration_ts:{scene}:{user_id}:{yyyyMMdd}} —— 当日浏览时长最后写入时间戳 STRING</li>
 *     <li>{@code community:feed:session:{session_id}} —— 会话已曝光帖子 HASH（field=post_id, value="1"）</li>
 * </ol>
 */
public final class PoolRedisKeys {

    private PoolRedisKeys() {
    }

    public static final String INVERTED_INDEX_PREFIX = "community:feed:inverted:";
    public static final String DISCOVER_INVERTED_INDEX = "community:feed:inverted:discover";
    public static final String FEATURED_INVERTED_INDEX = "community:feed:inverted:featured";

    /** 旧版主发现流倒排键名，冷启动按需幂等迁移至标准键 */
    public static final String LEGACY_DISCOVER_INVERTED_KEY = "community:scene:discover:inverted";

    public static final String POST_HASH_PREFIX = "community:post:";
    public static final String EXPOSURE_PREFIX = "community:post:exposure:";
    public static final String CLICK_PREFIX = "community:post:click:";
    public static final String VIEW_DEDUP_PREFIX = "community:post:view:";
    public static final String FINISH_DEDUP_PREFIX = "community:post:finish:";
    public static final String BROWSE_DURATION_PREFIX = "community:browse_duration:";
    public static final String BROWSE_DURATION_TS_PREFIX = "community:browse_duration_ts:";
    public static final String SESSION_PREFIX = "community:feed:session:";
    /** 数据恢复任务全局 Redisson 分布式锁键（防止多副本并发全量恢复引发写风暴） */
    public static final String RECOVERY_LOCK_KEY = "community:pool:recovery:lock";

    /** 频道/首页级 PV 聚合占位 ID（仅写 Redis community:post:0，不写 PG post_statistics） */
    public static final long PAGE_VIEW_AGGREGATE_POST_ID = 0L;

    /** 正排 HASH 在架/下架状态标准值 */
    public static final String HASH_STATUS_ONLINE = "online";
    public static final String HASH_STATUS_OFFLINE = "offline";

    // ── 正排 HASH 字段名常量（跨服务统一契约）─────────────────────────────────

    public static final String FIELD_POST_ID = "post_id";
    public static final String FIELD_STATUS = "status";
    public static final String FIELD_PUBLISH_TIME = "publish_time";
    public static final String FIELD_IS_PINNED = "is_pinned";
    public static final String FIELD_IS_FEATURED = "is_featured";
    public static final String FIELD_PIN_EXPIRE_AT = "pinned_expire_at";
    public static final String FIELD_VALID_VIEW_COUNT = "valid_view_uv";
    public static final String FIELD_FINISH_READ_COUNT = "complete_read_uv";
    public static final String FIELD_REAL_LIKE_COUNT = "real_like_count";
    public static final String FIELD_BASE_LIKE_COUNT = "base_like_count";
    public static final String FIELD_COVER = "cover";
    public static final String FIELD_TITLE = "title";
    public static final String FIELD_SUMMARY = "summary";
    public static final String FIELD_TAGS = "tags";
    public static final String FIELD_AUTHOR_NAME = "author_name";
    public static final String FIELD_SPACE_NAME = "space_name";
    public static final String FIELD_EXPOSURE_COUNT = "exposure_count";
    public static final String FIELD_PAGE_VIEW_COUNT = "page_view_count";
    public static final String FIELD_POST_TYPE = "post_type";
    public static final String FIELD_VIDEO_URL = "video_url";
    public static final String FIELD_VIDEO_DURATION = "video_duration";
    public static final String FIELD_COVER_TYPE = "cover_type";
    public static final String FIELD_COVER_URL = "cover_url";
    public static final String FIELD_CONTENT_SOURCE = "content_source";
    public static final String FIELD_TARGET_AUDIENCE = "target_audience";
    public static final String FIELD_UPDATED_AT = "updated_at";

    /** 精选频道（lite 模式）正排读取字段集合 */
    public static final List<String> FEATURED_FORWARD_HASH_FIELDS = List.of(
            FIELD_PUBLISH_TIME,
            FIELD_REAL_LIKE_COUNT,
            FIELD_STATUS,
            FIELD_UPDATED_AT
    );

    /** 主发现流（full 模式）正排读取字段集合 */
    public static final List<String> DISCOVER_FORWARD_HASH_FIELDS = List.of(
            FIELD_VIDEO_DURATION,
            FIELD_COVER_TYPE,
            FIELD_COVER_URL,
            FIELD_CONTENT_SOURCE,
            FIELD_TARGET_AUDIENCE,
            FIELD_UPDATED_AT,
            FIELD_POST_TYPE,
            FIELD_VIDEO_URL,
            FIELD_POST_ID,
            FIELD_STATUS,
            FIELD_PUBLISH_TIME,
            FIELD_IS_PINNED,
            FIELD_PIN_EXPIRE_AT,
            FIELD_REAL_LIKE_COUNT,
            FIELD_BASE_LIKE_COUNT,
            FIELD_COVER,
            FIELD_TITLE,
            FIELD_SUMMARY,
            FIELD_TAGS,
            FIELD_AUTHOR_NAME,
            FIELD_SPACE_NAME,
            FIELD_VALID_VIEW_COUNT,
            FIELD_FINISH_READ_COUNT,
            FIELD_EXPOSURE_COUNT
    );

    /**
     * 将场景名规范化为标准倒排索引名 {@code community:feed:inverted:{scene}}。
     */
    public static String invertedIndexNameForScene(String scene) {
        if (scene == null) {
            return "";
        }
        String trimmed = scene.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.startsWith(INVERTED_INDEX_PREFIX)) {
            return trimmed;
        }
        return INVERTED_INDEX_PREFIX + trimmed;
    }

    /**
     * 从倒排索引名中提取场景标识。
     */
    public static String sceneFromInvertedIndex(String indexName) {
        if (indexName == null) {
            return "";
        }
        String trimmed = indexName.trim();
        if (trimmed.startsWith(INVERTED_INDEX_PREFIX)) {
            return trimmed.substring(INVERTED_INDEX_PREFIX.length());
        }
        return trimmed;
    }

    public static String postHashKey(long postId) {
        return POST_HASH_PREFIX + postId;
    }

    public static String exposureKey(long userId) {
        return EXPOSURE_PREFIX + userId;
    }

    public static String clickKey(long userId) {
        return CLICK_PREFIX + userId;
    }

    public static String dedupKey(String dedupEvent, long userId) {
        if (PoolConstants.DEDUP_EVENT_FINISH_READ.equals(dedupEvent)) {
            return FINISH_DEDUP_PREFIX + userId;
        }
        return VIEW_DEDUP_PREFIX + userId;
    }

    public static String normalizeBrowseScene(String scene) {
        if (scene == null || scene.trim().isEmpty()) {
            return PoolConstants.SCENE_FEATURED;
        }
        return scene.trim();
    }

    public static String browseDurationKey(String scene, long userId, String dateKey) {
        return BROWSE_DURATION_PREFIX + normalizeBrowseScene(scene) + ":" + userId + ":" + dateKey;
    }

    public static String browseDurationTsKey(String scene, long userId, String dateKey) {
        return BROWSE_DURATION_TS_PREFIX + normalizeBrowseScene(scene) + ":" + userId + ":" + dateKey;
    }

    public static String sessionKey(String sessionId) {
        return SESSION_PREFIX + sessionId;
    }
}
