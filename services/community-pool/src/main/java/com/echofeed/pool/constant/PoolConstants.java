package com.echofeed.pool.constant;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 内容池核心业务常量定义，与 community 数据库表结构及平台微服务协议保持一致。
 */
public final class PoolConstants {

    private PoolConstants() {
    }

    // ── 帖子状态枚举（对齐 03_init_community.sql）──────────────────────────────

    /** 已发布 */
    public static final int POST_STATUS_PUBLISHED = 1;
    /** 已下架 */
    public static final int POST_STATUS_UNPUBLISHED = 2;
    /** 定时待发布 */
    public static final int POST_STATUS_SCHEDULED = 3;
    /** 定时发布失败 */
    public static final int POST_STATUS_SCHEDULE_FAILED = 4;

    // ── 在架状态（用于轻量倒排持久化表 community_post_rank_reverse）─────────────

    /** 在架 */
    public static final short SHELF_STATUS_ON_SHELF = 0;
    /** 下架 */
    public static final short SHELF_STATUS_OFF_SHELF = 1;

    // ── 帖子类型与封面类型枚举 ────────────────────────────────────────────────

    /** 图文帖 */
    public static final int POST_TYPE_IMAGE_TEXT = 1;
    /** 文字帖 */
    public static final int POST_TYPE_TEXT = 2;
    /** 视频帖 */
    public static final int POST_TYPE_VIDEO = 3;

    /** 图片封面 */
    public static final int COVER_TYPE_IMAGE = 1;
    /** 文字封面 */
    public static final int COVER_TYPE_TEXT = 2;
    /** 视频封面 */
    public static final int COVER_TYPE_VIDEO = 3;

    /** 媒体类型：图片 */
    public static final int MEDIA_TYPE_IMAGE = 1;
    /** 媒体类型：视频 */
    public static final int MEDIA_TYPE_VIDEO = 2;
    /** 媒体类型：其他 */
    public static final int MEDIA_TYPE_OTHER = 3;

    // ── 目标受众 / 频道枚举 ──────────────────────────────────────────────────

    /** 主发现流（discover） */
    public static final int TARGET_AUDIENCE_DISCOVER = 1;
    /** 精选频道（featured） */
    public static final int TARGET_AUDIENCE_FEATURED = 2;
    /** 兼容历史全频道枚举值，消费侧统一展开为 {1, 2} */
    public static final int TARGET_AUDIENCE_ALL = 3;

    // ── 正排批量查询模式（与 community-gateway 协议一致）───────────────────────

    /** 完整正排投影模式（discover / full） */
    public static final int COMMUNITY_TYPE_DISCOVER = 1;
    /** 轻量排序投影模式（featured / lite） */
    public static final int COMMUNITY_TYPE_FEATURED = 2;

    // ── 场景与模式常量 ───────────────────────────────────────────────────────

    public static final String SCENE_DISCOVER = "discover";
    public static final String SCENE_FEATURED = "featured";
    public static final String SCENE_MODE_FULL = "full";
    public static final String SCENE_MODE_LITE = "lite";

    // ── 多场景置顶类型（tbl_post_scene_pins.pin_type）─────────────────────────

    /** 强置顶（排在精排队列最前端） */
    public static final short PIN_TYPE_STRONG = 1;
    /** 优质加权置顶（精排公式叠加 pin_bonus） */
    public static final short PIN_TYPE_QUALITY = 2;

    /** 默认置顶有效期 72 小时 */
    public static final Duration DEFAULT_PIN_DURATION = Duration.ofHours(72);

    /** 默认当日浏览时长阈值（秒） */
    public static final long DEFAULT_DURATION_LOCK_THRESHOLD = 1800L;

    // ── Kafka 默认 Topic 与消费组 ─────────────────────────────────────────────

    public static final String DEFAULT_POST_EVENTS_TOPIC = "community.post.events";
    public static final String DEFAULT_TRACK_EVENTS_TOPIC = "community.track.events";
    public static final String DEFAULT_POST_EVENT_GROUP = "community-pool-event-consumer";
    public static final String DEFAULT_REPORT_EVENT_GROUP = "community-pool-report-consumer";

    // ── 帖子生命周期事件类型（community.post.events payload.event_type）──────────

    public static final String POST_EVENT_CREATE = "create";
    public static final String POST_EVENT_UPDATE = "update";
    public static final String POST_EVENT_PUBLISH = "publish";
    public static final String POST_EVENT_UNPUBLISH = "unpublish";
    public static final String POST_EVENT_DELETE = "delete";
    public static final String POST_EVENT_AUDIENCE_EXCHANGE = "audience_exchange";
    public static final String POST_EVENT_PIN = "pin";
    public static final String POST_EVENT_UNPIN = "unpin";
    public static final String POST_EVENT_LIKE = "like";
    public static final String POST_EVENT_UNLIKE = "unlike";

    public static final Set<String> KNOWN_POST_EVENTS = Set.of(
            POST_EVENT_CREATE,
            POST_EVENT_UPDATE,
            POST_EVENT_PUBLISH,
            POST_EVENT_UNPUBLISH,
            POST_EVENT_DELETE,
            POST_EVENT_AUDIENCE_EXCHANGE,
            POST_EVENT_PIN,
            POST_EVENT_UNPIN,
            POST_EVENT_LIKE,
            POST_EVENT_UNLIKE
    );

    // ── 社区行为埋点事件类型（community.track.events payload.event）─────────────

    public static final String REPORT_EVENT_PAGE_VIEW = "community_page_view";
    public static final String REPORT_EVENT_POST_EXPOSURE = "community_post_exposure";
    public static final String REPORT_EVENT_POST_CLICK = "community_post_click";
    public static final String REPORT_EVENT_POST_VIEW = "community_post_view";
    public static final String REPORT_EVENT_POST_FINISH_READ = "community_post_finish_read";
    public static final String REPORT_EVENT_POST_LIKE = "community_post_like";
    public static final String REPORT_EVENT_POST_STAY = "community_post_stay";
    public static final String REPORT_EVENT_POST_STAY_LEGACY = "community_post_stay_duration";
    public static final String REPORT_EVENT_CLICK_CREATE_POST = "community_click_create_post";
    public static final String REPORT_EVENT_SUBMIT_CREATE_POST = "community_submit_create_post";

    // ── 去重维度标识 ─────────────────────────────────────────────────────────

    public static final String DEDUP_EVENT_VIEW = "view";
    public static final String DEDUP_EVENT_FINISH_READ = "finish";

    /**
     * 展开目标受众列表：将历史兼容值 3 展开为 [1, 2]，并保序去重。
     */
    public static List<Integer> expandTargetAudiences(List<Integer> audiences) {
        if (audiences == null || audiences.isEmpty()) {
            return List.of();
        }
        Set<Integer> seen = new LinkedHashSet<>(audiences.size() + 1);
        for (Integer audience : audiences) {
            if (audience == null) {
                continue;
            }
            if (audience == TARGET_AUDIENCE_ALL) {
                seen.add(TARGET_AUDIENCE_DISCOVER);
                seen.add(TARGET_AUDIENCE_FEATURED);
            } else {
                seen.add(audience);
            }
        }
        return new ArrayList<>(seen);
    }

    /**
     * 判断事件类型是否为轻量字段更新事件（like / unlike / pin / unpin）。
     */
    public static boolean isLightweightPostEvent(String eventType) {
        return POST_EVENT_LIKE.equals(eventType)
                || POST_EVENT_UNLIKE.equals(eventType)
                || POST_EVENT_PIN.equals(eventType)
                || POST_EVENT_UNPIN.equals(eventType);
    }
}
