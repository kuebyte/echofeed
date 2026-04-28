package com.echofeed.gateway.constant;

import java.time.ZoneId;

/**
 * 社区网关核心业务常量定义。
 */
public final class CommunityConstants {

    private CommunityConstants() {
    }

    /**
     * 服务端默认时区（用于时间区间门禁、相对时间与日期键格式化）
     */
    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");

    // 业务场景标识
    public static final String SCENE_DISCOVER = "discover";
    public static final String SCENE_FEATURED = "featured";

    // 下游约定的整型社区频道编码
    public static final int COMMUNITY_TYPE_DISCOVER = 1;
    public static final int COMMUNITY_TYPE_FEATURED = 2;

    // 封面类型
    public static final int COVER_TYPE_IMAGE = 1;
    public static final int COVER_TYPE_TEXT = 2;
    public static final int COVER_TYPE_VIDEO = 3;

    // 帖子类型
    public static final int POST_TYPE_IMAGE = 1;
    public static final int POST_TYPE_TEXT = 2;
    public static final int POST_TYPE_VIDEO = 3;

    // 内容来源分类（1=创作者/官方，2=普通成员）
    public static final int CONTENT_SOURCE_CREATOR = 1;
    public static final int CONTENT_SOURCE_MEMBER = 2;

    // 帖子目标受众频道
    public static final int TARGET_AUDIENCE_DISCOVER = 1;
    public static final int TARGET_AUDIENCE_FEATURED = 2;

    // 上游在架状态字符串
    public static final String POST_STATUS_ONLINE = "online";
    public static final String POST_STATUS_OFFLINE = "offline";

    // 对外 FeedCard 在架状态整型（0=在线，1=下架）
    public static final int FEED_CARD_STATUS_PUBLISHED = 0;
    public static final int FEED_CARD_STATUS_OFFLINE = 1;

    // 多场景置顶类型
    public static final String SCENE_PIN_TYPE_STRONG = "strong";
    public static final String SCENE_PIN_TYPE_QUALITY = "quality";

    // 点赞动作枚举值
    public static final String LIKE_ACTION_LIKE = "like";
    public static final String LIKE_ACTION_UNLIKE = "unlike";

    // 业务错误 reason 常量
    public static final String REASON_POST_REMOVED = "post_removed";
    public static final String REASON_LIKE_RATE_LIMIT = "like_rate_limit";

    // 卡片与批量接口上限
    public static final int MAX_FEED_CARD_TAGS = 3;
    public static final int MAX_POST_IMAGES = 9;
    public static final int MAX_BATCH_POST_IDS = 50;
    public static final int MAX_SESSION_ID_LEN = 64;

    // 社区入口菜单键
    public static final String ENTRY_MENU = "community_menu";

    // 通用 RBAC 角色标识
    public static final String ROLE_USER = "user";
    public static final String ROLE_CREATOR = "creator";
    public static final String ROLE_ADMIN = "admin";

    // 网关对外兼容状态码常量
    public static final int CODE_BAD_REQUEST = 400;
    public static final int CODE_UNAUTHORIZED = 401;
    public static final int CODE_FORBIDDEN = 403;
    public static final int CODE_NOT_FOUND = 404;
    public static final int CODE_TOO_MANY_LIKES = 405;
    public static final int CODE_GONE = 410;
    public static final int CODE_LOCKED = 423;
    public static final int CODE_RATE_LIMITED = 429;
    public static final int CODE_INTERNAL_ERROR = 500;
    public static final int CODE_SERVICE_UNAVAILABLE = 503;
    public static final int CODE_UNLOGIN = 101;

    /**
     * 规范化用户角色字符串，未知或空值统一回退为 user。
     */
    public static String normalizeRole(String role) {
        if (role == null) {
            return ROLE_USER;
        }
        String normalized = role.trim().toLowerCase();
        return switch (normalized) {
            case ROLE_ADMIN, ROLE_CREATOR, ROLE_USER -> normalized;
            default -> ROLE_USER;
        };
    }

    /**
     * 将场景名映射为下游约定的 community_type 编码。
     */
    public static int communityTypeFromScene(String scene) {
        return SCENE_FEATURED.equals(scene) ? COMMUNITY_TYPE_FEATURED : COMMUNITY_TYPE_DISCOVER;
    }
}
