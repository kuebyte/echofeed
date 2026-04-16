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
 * 对应 {@code tbl_score_content_state} 表（内容计分当前状态表，每内容每积分来源唯一一行）。
 */
@Data
@TableName("tbl_score_content_state")
public class ScoreContentStateEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("content_type")
    private Short contentType;

    @TableField("content_id")
    private Long contentId;

    @TableField("source")
    private Short source;

    @TableField("user_id")
    private Long userId;

    @TableField("space_id")
    private Long spaceId;

    @TableField("attributed_month")
    private LocalDate attributedMonth;

    @TableField("points")
    private Integer points;

    @TableField("status")
    private Short status;

    @TableField("first_occurred_at")
    private Instant firstOccurredAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;

    @TableField("version")
    private Integer version;
}
