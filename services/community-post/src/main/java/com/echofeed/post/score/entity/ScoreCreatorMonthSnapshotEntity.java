package com.echofeed.post.score.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;

/**
 * 对应 {@code tbl_score_creator_month_snapshot} 表（创作者月度贡献快照表）。
 */
@Data
@TableName("tbl_score_creator_month_snapshot")
public class ScoreCreatorMonthSnapshotEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("batch_id")
    private Long batchId;

    @TableField("month")
    private LocalDate month;

    @TableField("space_id")
    private Long spaceId;

    @TableField("user_id")
    private Long userId;

    @TableField("user_name")
    private String userName;

    @TableField("points")
    private Integer points;
}
