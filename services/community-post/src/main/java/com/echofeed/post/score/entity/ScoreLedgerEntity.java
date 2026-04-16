package com.echofeed.post.score.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;
import java.time.LocalDate;

/**
 * 对应 {@code tbl_score_ledger} 表（积分变动只追加流水账本表）。
 */
@Data
@TableName("tbl_score_ledger")
public class ScoreLedgerEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("content_type")
    private Short contentType;

    @TableField("content_id")
    private Long contentId;

    @TableField("source")
    private Short source;

    @TableField("event")
    private Short event;

    @TableField("delta")
    private Integer delta;

    @TableField("user_id")
    private Long userId;

    @TableField("user_name")
    private String userName;

    @TableField("space_id")
    private Long spaceId;

    @TableField("space_name")
    private String spaceName;

    @TableField("attributed_month")
    private LocalDate attributedMonth;

    @TableField("occurred_at")
    private Instant occurredAt;

    @TableField("origin_occurred_at")
    private Instant originOccurredAt;

    @TableField("idempotency_key")
    private String idempotencyKey;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Instant createdAt;
}
