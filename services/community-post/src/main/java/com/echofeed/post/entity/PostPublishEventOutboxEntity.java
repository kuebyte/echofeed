package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.kuebyte.base.mybatis.typehandler.RawJsonbStringTypeHandler;
import lombok.Data;

/**
 * 定时发布事务型事件发件箱实体（映射 {@code tbl_post_publish_event_outbox} 表）。
 */
@Data
@TableName(value = "tbl_post_publish_event_outbox", autoResultMap = true)
public class PostPublishEventOutboxEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("event_key")
    private String eventKey;

    @TableField("post_id")
    private Long postId;

    private String topic;

    @TableField(value = "payload", typeHandler = RawJsonbStringTypeHandler.class)
    private String payload;

    @TableField("attempt_count")
    private Integer attemptCount;

    @TableField("next_attempt_at")
    private Long nextAttemptAt;

    @TableField("lease_owner")
    private String leaseOwner;

    @TableField("lease_expire_at")
    private Long leaseExpireAt;

    @TableField("delivered_at")
    private Long deliveredAt;

    @TableField("last_failure_code")
    private String lastFailureCode;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
