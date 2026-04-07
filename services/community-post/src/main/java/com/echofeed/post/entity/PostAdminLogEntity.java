package com.echofeed.post.entity;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 帖子运营审计日志写入模型（零 DDL 复用 {@code tbl_community_comment_admin_logs}，
 * 固定以 {@code scope='post'}、{@code action='unpublish'}、{@code comment_id=NULL} 落盘，
 * 与评论审计记录严格隔离）。
 */
@Data
@Builder
public class PostAdminLogEntity {

    private String scene;
    private String scope;
    private String action;
    private Long postId;
    private Long operatorId;
    private String operatorName;
    private String clientRequestId;
    private String beforeState;
    private String afterState;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
