package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 帖子定时发布任务实体（映射 {@code tbl_post_publish_tasks} 表）。
 */
@Data
@TableName("tbl_post_publish_tasks")
public class PostPublishTaskEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("post_id")
    private Long postId;

    private Integer generation;

    private Short status;

    @TableField("scheduled_at")
    private Long scheduledAt;

    @TableField("next_attempt_at")
    private Long nextAttemptAt;

    @TableField("attempt_count")
    private Integer attemptCount;

    @TableField("lease_owner")
    private String leaseOwner;

    @TableField("lease_expire_at")
    private Long leaseExpireAt;

    @TableField("failure_code")
    private String failureCode;

    @TableField("failure_reason")
    private String failureReason;

    @TableField("idempotency_key")
    private String idempotencyKey;

    @TableField("request_hash")
    private String requestHash;

    @TableField("request_id")
    private String requestId;

    @TableField("created_by")
    private Long createdBy;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;

    @TableField("finished_at")
    private Long finishedAt;
}
