package com.echofeed.post.constant;

import java.time.Duration;
import java.time.ZoneId;

/**
 * 帖子核心与跨子域公共常量（拆分原跨 6 域魔数常量类，仅保留帖子与全局通用约定）。
 */
public final class PostConstants {

    private PostConstants() {
    }

    /**
     * 业务默认时区（Asia/Shanghai）
     */
    public static final ZoneId SHANGHAI_ZONE = ZoneId.of("Asia/Shanghai");

    // -------- 帖子字段长度与数量上限 --------
    public static final int TITLE_MAX_LEN = 50;
    public static final int CONTENT_MAX_LEN = 1000;
    public static final int SUMMARY_MAX_LEN = 255;
    public static final int COVER_URL_MAX_LEN = 512;
    public static final int IMAGES_MAX_COUNT = 9;
    public static final int MEDIA_MAX_COUNT = 9;
    public static final int TAG_MAX_COUNT = 3;
    public static final int BASE_LIKE_MIN = 0;
    public static final int BASE_LIKE_MAX = 99;
    public static final int VIDEO_MAX_DURATION_SEC = 600;

    // -------- 置顶与列表保护 --------
    public static final int PIN_MAX_COUNT = 2;
    public static final Duration DEFAULT_PIN_DURATION = Duration.ofHours(72);
    public static final int LIST_PAGE_SIZE_MAX = 500;
    public static final int LIST_ALL_MAX_LIMIT = 10000;
    public static final int BATCH_DETAIL_MAX_IDS = 50;

    // -------- 在架展示状态 --------
    public static final int SHELF_STATUS_ON = 0;
    public static final int SHELF_STATUS_OFF = 1;

    // -------- 封面与媒体类型编码 --------
    public static final int COVER_TYPE_IMAGE = 1;
    public static final int COVER_TYPE_TEXT = 2;
    public static final int COVER_TYPE_VIDEO = 3;
    public static final int COVER_RATIO_4_TO_3 = 1;
    public static final int COVER_RATIO_3_TO_4 = 2;

    public static final int MEDIA_TYPE_IMAGE = 1;
    public static final int MEDIA_TYPE_VIDEO = 2;
    public static final int MEDIA_TYPE_OTHER = 3;

    // -------- 角色常量 --------
    public static final String ROLE_USER = "user";
    public static final String ROLE_CREATOR = "creator";
    public static final String ROLE_ADMIN = "admin";

    // -------- 双场景标识 --------
    public static final String SCENE_DISCOVER = "discover";
    public static final String SCENE_FEATURED = "featured";

    // -------- 定时发布约束 --------
    public static final long SCHEDULED_PUBLISH_MIN_DELAY_ADMIN_SEC = 10 * 60L;
    public static final long SCHEDULED_PUBLISH_MIN_DELAY_CLIENT_SEC = 30L;
    public static final long MAX_SCHEDULED_UNIX_SEC = 253402300799L;

    public static final String SCHEDULE_FAIL_EXECUTION = "SCHEDULE_EXECUTION_FAILED";
    public static final String SCHEDULE_FAIL_OVERDUE = "SCHEDULE_OVERDUE_EXPIRED";
    public static final String SCHEDULE_FAIL_INVARIANT = "SCHEDULE_INTERNAL_INVARIANT_BROKEN";

    // -------- Kafka 帖子事件类型 --------
    public static final String POST_EVENT_CREATE = "create";
    public static final String POST_EVENT_UPDATE = "update";
    public static final String POST_EVENT_PUBLISH = "publish";
    public static final String POST_EVENT_UNPUBLISH = "unpublish";
    public static final String POST_EVENT_DELETE = "delete";
    public static final String POST_EVENT_PIN = "pin";
    public static final String POST_EVENT_UNPIN = "unpin";
    public static final String POST_EVENT_LIKE = "like";
    public static final String POST_EVENT_UNLIKE = "unlike";
    public static final String POST_EVENT_AUDIENCE_EXCHANGE = "audience_exchange";

    // -------- 匿名展示常量 --------
    public static final String ANON_AUTHOR_NAME = "匿名用户";
    public static final String ANON_AVATAR_URL = "/assets/anonymous-user.svg";

    // -------- ID 发号器 bizTag --------
    public static final String BIZ_TAG_POST = "post_id";
    public static final String BIZ_TAG_COMMENT = "comment_id";
    public static final String BIZ_TAG_CLUE = "clue_id";
    public static final String BIZ_TAG_TEMPLATE_GROUP = "template_group_id";
    public static final String BIZ_TAG_TEMPLATE_ITEM = "template_item_id";

    // -------- Outbox 死信标识 --------
    public static final String OUTBOX_DEAD_LETTER_CODE = "DEAD_LETTER";

    /**
     * 按 Unicode 码点统计字符数量（准确计算多字节汉字与 Emoji 长度）。
     */
    public static int codePointCount(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return text.codePointCount(0, text.length());
    }
}
