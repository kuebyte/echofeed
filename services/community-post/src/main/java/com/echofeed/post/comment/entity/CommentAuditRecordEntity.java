package com.echofeed.post.comment.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评论同步审核记录表持久化实体（对应 {@code tbl_community_comment_audit_records}）。
 */
@Data
@TableName("tbl_community_comment_audit_records")
public class CommentAuditRecordEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String scene;

    @TableField("execution_id")
    private String executionId;

    @TableField("actor_id")
    private Long actorId;

    @TableField("client_request_id")
    private String clientRequestId;

    @TableField("comment_id")
    private Long commentId;

    private String provider;

    private String result;

    @TableField("reason_code")
    private String reasonCode;

    @TableField("provider_request_id")
    private String providerRequestId;

    @TableField("policy_version")
    private String policyVersion;

    @TableField("model_version")
    private String modelVersion;

    @TableField("latency_ms")
    private Integer latencyMs;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    private Integer deleted;
}
