package com.echofeed.post.score.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;

/**
 * 对应 {@code tbl_score_snapshot_batch} 表（月度贡献榜快照生成批次表）。
 */
@Data
@TableName("tbl_score_snapshot_batch")
public class ScoreSnapshotBatchEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("cutoff_at")
    private Instant cutoffAt;

    @TableField("status")
    private Short status;

    /**
     * PostgreSQL {@code date[]} 月份数组字面量（如 {@code {2026-11-01,2026-12-01}}）
     */
    @TableField("months")
    private String months;

    @TableField("started_at")
    private Instant startedAt;

    @TableField("finished_at")
    private Instant finishedAt;

    @TableField("error")
    private String error;
}
