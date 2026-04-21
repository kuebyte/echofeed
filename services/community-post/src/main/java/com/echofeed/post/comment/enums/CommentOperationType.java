package com.echofeed.post.comment.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 评论接口元数据枚举：仅用于拦截器注解与监控切面标注操作指标标签、精选准入约束、管理权限位及错误上下文文案。
 */
@Getter
@RequiredArgsConstructor
public enum CommentOperationType {

    // -------- C 端内部接口（11 个路由） --------
    CREATE(
            "create",
            false,
            true,
            AdminPermission.NONE,
            "create",
            "请求结果待确认，请保留原请求号与原参数确认发布结果"
    ),
    FEATURED_CREATE(
            "featured_create",
            false,
            true,
            AdminPermission.NONE,
            "create",
            "请求结果待确认，请刷新评论列表与评论机会状态"
    ),
    LIST("list", false, true, AdminPermission.NONE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    REPLIES("replies", false, false, AdminPermission.NONE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    DELETE("delete", false, true, AdminPermission.NONE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    LIKE("like", false, true, AdminPermission.NONE, "like", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    LOCATE("locate", false, true, AdminPermission.NONE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    SUMMARY("summary", false, true, AdminPermission.NONE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    REMINDERS("reminders", false, false, AdminPermission.NONE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    UNREAD_COUNT("unread", false, false, AdminPermission.NONE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    MARK_READ("read", false, false, AdminPermission.NONE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    MARK_ALL_READ(
            "read_all",
            false,
            false,
            AdminPermission.NONE,
            "",
            "请求结果待确认，请刷新消息列表和未读数后再决定是否全部已读"
    ),

    // -------- 管理端接口（15 个路由） --------
    ADMIN_PIN("pin", true, false, AdminPermission.PIN_OR_MODERATE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    ADMIN_POST_COMMENTS("admin_list", true, false, AdminPermission.VIEW, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    ADMIN_POST_SETTING_UPDATE(
            "admin_post_setting_update",
            true,
            true,
            AdminPermission.MANAGE_SETTING,
            "",
            CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE
    ),
    ADMIN_MANAGE_LIST("admin_manage_list", true, true, AdminPermission.VIEW, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    ADMIN_DETAIL("admin_detail", true, true, AdminPermission.VIEW, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    ADMIN_ACTION("admin_action", true, true, AdminPermission.PIN_OR_MODERATE, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    FEATURED_ADMIN_ACTION(
            "featured_admin_action",
            true,
            true,
            AdminPermission.PIN_OR_MODERATE,
            "",
            CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE
    ),
    ADMIN_OPERATIONS("admin_operations", true, true, AdminPermission.VIEW, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    ADMIN_SCENE_SETTING("admin_setting", true, true, AdminPermission.VIEW, "", CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE),
    ADMIN_SCENE_SETTING_UPDATE(
            "admin_setting_update",
            true,
            true,
            AdminPermission.MANAGE_SETTING,
            "",
            CommentOperationType.DEFAULT_RESULT_UNKNOWN_MESSAGE
    );

    public static final String DEFAULT_RESULT_UNKNOWN_MESSAGE = "请求结果待确认，请刷新相关列表或状态";

    /**
     * 监控指标 {@code community.comment.operation.duration} 的 {@code operation} 标签值（冻结不可变）。
     */
    private final String metricTag;

    /**
     * 是否为管理端接口操作。
     */
    private final boolean admin;

    /**
     * 是否允许在精选场景执行。
     */
    private final boolean featuredAllowed;

    /**
     * 管理端执行该操作所需的权限位。
     */
    private final AdminPermission adminPermission;

    /**
     * Redis 限流键动作段（仅发评与点赞配置非空值，保证限流键前缀稳定）。
     */
    private final String rateLimitAction;

    /**
     * 发生 {@code result_unknown} 异常时的精确客户端提示文案。
     */
    private final String resultUnknownMessage;

    /**
     * 按发评场景返回对应的发评操作类型。
     */
    public static CommentOperationType forCreate(String scene) {
        return CommentScene.isFeatured(scene) ? FEATURED_CREATE : CREATE;
    }

    /**
     * 按管理场景返回对应的治理动作操作类型。
     */
    public static CommentOperationType forAdminAction(CommentScene scene) {
        return scene == CommentScene.FEATURED ? FEATURED_ADMIN_ACTION : ADMIN_ACTION;
    }

    public boolean isPostUnavailableConflict() {
        return this == FEATURED_ADMIN_ACTION;
    }

    public boolean isCommentUnavailableConflict() {
        return this == ADMIN_ACTION || this == FEATURED_ADMIN_ACTION;
    }

    public boolean isCommentUnavailableNotFound() {
        return this == ADMIN_DETAIL || this == ADMIN_OPERATIONS;
    }

    public boolean isContentRejectedConsumesOpportunity() {
        return this == FEATURED_CREATE;
    }

    public boolean isLocateBudgetError() {
        return this == LOCATE;
    }

    /**
     * 管理端操作所需权限位。
     */
    public enum AdminPermission {
        NONE,
        VIEW,
        PIN_OR_MODERATE,
        MANAGE_SETTING
    }
}
