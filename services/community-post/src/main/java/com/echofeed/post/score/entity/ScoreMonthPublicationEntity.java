package com.echofeed.post.score.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;
import java.time.LocalDate;

/**
 * 对应 {@code tbl_score_month_publication} 表（月度贡献榜已发布生效版本指针表）。
 */
@Data
@TableName("tbl_score_month_publication")
public class ScoreMonthPublicationEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("month")
    private LocalDate month;

    @TableField("batch_id")
    private Long batchId;

    @TableField("cutoff_at")
    private Instant cutoffAt;

    @TableField("published_at")
    private Instant publishedAt;

    @TableField("revised")
    private Boolean revised;

    @TableField("delayed")
    private Boolean delayed;
}
