package com.echofeed.post.comment.constant;

import com.echofeed.post.constant.PostConstants;

/**
 * 评论、互动提醒与评论管理子域核心业务常量（严格冻结外部协议值与 Redis 键前缀）。
 */
public final class CommentConstants {

    private CommentConstants() {
    }

    // -------- 场景常量 --------
    public static final String SCENE_DISCOVER = PostConstants.SCENE_DISCOVER;
    public static final String SCENE_FEATURED = PostConstants.SCENE_FEATURED;

    // -------- 评论状态编码（对应 tbl_community_comments.status） --------
    public static final int STATUS_PUBLISHED = 1;
    public static final int STATUS_PENDING_SELECTION = 2;
    public static final int STATUS_NOT_SELECTED = 3;
    public static final int STATUS_USER_DELETED = 4;
    public static final int STATUS_RISK_DELETED = 5;

    // -------- 匿名展示常量 --------
    public static final String ANONYMOUS_AVATAR = PostConstants.ANON_AVATAR_URL;
    public static final String ANONYMOUS_NAME_PREFIX = PostConstants.ANON_AUTHOR_NAME;
    public static final String RISK_DELETED_SELF_CONTENT = "该评论因不符合社区规范已被隐藏";

    // -------- 游标与分页预算上限 --------
    public static final String CURSOR_ORDER_V1 = "like_desc_time_asc_v1";
    public static final int MAX_CURSOR_LEN = 8192;
    public static final int MAX_REPLY_PAGE_SIZE = 500;
    public static final int MAX_RESPONSE_BYTES = 4 << 20;
    public static final int PAGE_RESPONSE_BUDGET = 3 << 20;
    public static final int PAGE_CURSOR_RESERVE = 8 << 10;
    public static final int DEFAULT_ADMIN_PAGE_SIZE = 20;
    public static final int ADMIN_DETAIL_SUBLIST_LIMIT = 50;
    public static final int FEATURED_ROOT_PAGE_SIZE = 10;
    public static final int FEATURED_CONTENT_MAX_GRAPHEMES = 500;

    // -------- 作者快照长度限制 --------
    public static final int MAX_AUTHOR_NAME_CODEPOINTS = 256;
    public static final int MAX_AUTHOR_SPACE_NAME_CODEPOINTS = 512;
    public static final int MAX_AUTHOR_AVATAR_BYTES = 2048;

    // -------- 批量接口上限 --------
    public static final int MAX_SUMMARY_POST_IDS = 50;
    public static final int MAX_READ_REMINDER_IDS = 100;
    public static final int REMINDER_PAGE_SIZE = 20;

    // -------- Redis 冻结键前缀（严禁变更） --------
    public static final String REDIS_KEY_RATE_LIMIT_PREFIX = "community:comment:limit:";
    public static final String REDIS_KEY_OPPORTUNITY_LOCK_PREFIX = "community:comment:opportunity:lock:";

    // -------- Micrometer 冻结指标名（严禁变更） --------
    public static final String METRIC_OPERATION_DURATION = "community.comment.operation.duration";

    // -------- 稳定业务错误原因码（reason） --------
    public static final String REASON_INVALID_ARGUMENT = "invalid_argument";
    public static final String REASON_INVALID_CONTENT = "invalid_content";
    public static final String REASON_INVALID_SCENE = "invalid_scene";
    public static final String REASON_INVALID_CURSOR = "invalid_cursor";
    public static final String REASON_CURSOR_EXPIRED = "cursor_expired";
    public static final String REASON_REQUEST_TOO_LARGE = "request_too_large";
    public static final String REASON_UNAUTHENTICATED = "unauthenticated";
    public static final String REASON_PERMISSION_DENIED = "permission_denied";
    public static final String REASON_SCENE_DISABLED = "scene_disabled";
    public static final String REASON_POST_UNAVAILABLE = "post_unavailable";
    public static final String REASON_COMMENT_UNAVAILABLE = "comment_unavailable";
    public static final String REASON_PARENT_UNAVAILABLE = "parent_unavailable";
    public static final String REASON_COMMENTS_DISABLED = "comments_disabled";
    public static final String REASON_ANONYMOUS_DISABLED = "anonymous_disabled";
    public static final String REASON_CONTENT_REJECTED = "content_rejected";
    public static final String REASON_AUDIT_TIMEOUT = "audit_timeout";
    public static final String REASON_AUDIT_UNAVAILABLE = "audit_unavailable";
    public static final String REASON_RATE_LIMITED = "rate_limited";
    public static final String REASON_RATE_LIMIT_UNAVAILABLE = "rate_limit_unavailable";
    public static final String REASON_BUSY_RETRY_LATER = "busy_retry_later";
    public static final String REASON_IDEMPOTENCY_CONFLICT = "idempotency_conflict";
    public static final String REASON_PIN_CONFLICT = "pin_conflict";
    public static final String REASON_VERSION_CONFLICT = "version_conflict";
    public static final String REASON_STATE_CONFLICT = "state_conflict";
    public static final String REASON_OPPORTUNITY_CONSUMED = "opportunity_consumed";
    public static final String REASON_LOCATE_TOO_COMPLEX = "locate_too_complex";
    public static final String REASON_IDENTITY_UNAVAILABLE = "identity_unavailable";
    public static final String REASON_PROFILE_UNAVAILABLE = "profile_unavailable";
    public static final String REASON_CONFIGURATION_UNAVAILABLE = "configuration_unavailable";
    public static final String REASON_RESULT_UNKNOWN = "result_unknown";
    public static final String REASON_INTERNAL_ERROR = "internal_error";

    // -------- 目标定位状态 --------
    public static final String TARGET_AVAILABLE = "available";
    public static final String TARGET_DELETED = "deleted";
    public static final String TARGET_UNAVAILABLE = "unavailable";
    public static final String TARGET_POST_UNAVAILABLE = "post_unavailable";
    public static final String TARGET_VISIBLE = "visible";
    public static final String TARGET_ONLY_ME = "onlyMe";
    public static final String TARGET_RISK_DELETED = "riskDeleted";

    // -------- 互动提醒类型 --------
    public static final String REMINDER_TYPE_REPLY = "reply";
    public static final String REMINDER_TYPE_LIKE = "like";

    // -------- 角色策略编码 --------
    public static final int ROLE_LEVEL_ANY = 0;
    public static final int ROLE_LEVEL_USER = 1;
    public static final int ROLE_LEVEL_CREATOR_OR_ADMIN = 2;

    // -------- 管理端评论日志 scope 与 action 常量 --------
    public static final String LOG_SCOPE_COMMENT = "comment";
    public static final String LOG_SCOPE_SCENE = "scene";
    public static final String LOG_SCOPE_POST = "post";
    public static final String LOG_ACTION_LEGACY_PIN = "legacyPin";
    public static final String LOG_ACTION_SET_SCENE_ENABLED = "setSceneEnabled";
    public static final String LOG_ACTION_SET_POST_COMMENTS_ENABLED = "setPostCommentsEnabled";
}
