package com.echofeed.post.score.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;

/**
 * 对应 {@code tbl_score_space_month_snapshot} 表（空间/圈子月度贡献快照表）。
 */
@Data
@TableName("tbl_score_space_month_snapshot")
public class ScoreSpaceMonthSnapshotEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("batch_id")
    private Long batchId;

    @TableField("month")
    private LocalDate month;

    @TableField("space_id")
    private Long spaceId;

    @TableField("space_name")
    private String spaceName;

    @TableField("total_points")
    private Integer totalPoints;

    @TableField("post_base")
    private Integer postBase;

    @TableField("post_featured")
    private Integer postFeatured;

    @TableField("comment_base")
    private Integer commentBase;

    @TableField("comment_featured")
    private Integer commentFeatured;

    @TableField("contributor_count")
    private Integer contributorCount;

    @TableField("featured_post_count")
    private Integer featuredPostCount;

    @TableField("rank")
    private Integer rank;
}
