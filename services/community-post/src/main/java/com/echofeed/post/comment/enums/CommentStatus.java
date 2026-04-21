package com.echofeed.post.comment.enums;

import com.echofeed.post.comment.constant.CommentConstants;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 评论持久化状态枚举（映射 {@code tbl_community_comments.status}）。
 */
@Getter
@RequiredArgsConstructor
public enum CommentStatus {

    PUBLISHED(CommentConstants.STATUS_PUBLISHED, "selected"),
    PENDING_SELECTION(CommentConstants.STATUS_PENDING_SELECTION, "pendingSelection"),
    NOT_SELECTED(CommentConstants.STATUS_NOT_SELECTED, "notSelected"),
    USER_DELETED(CommentConstants.STATUS_USER_DELETED, "userDeleted"),
    RISK_DELETED(CommentConstants.STATUS_RISK_DELETED, "riskDeleted");

    private final int code;
    private final String featuredName;

    /**
     * 将数据库状态码映射为精选频道对外状态枚举名。
     */
    public static String featuredNameOf(int statusCode) {
        for (CommentStatus status : values()) {
            if (status.code == statusCode) {
                return status.featuredName;
            }
        }
        return "";
    }
}
