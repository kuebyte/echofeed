package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 帖子行为统计汇总实体（映射 {@code post_statistics} 表）。
 */
@Data
@TableName("post_statistics")
public class PostStatisticsEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("post_id")
    private Long postId;

    @TableField("valid_view_count")
    private Long validViewCount;

    @TableField("finish_read_count")
    private Long finishReadCount;

    @TableField("exposure_count")
    private Long exposureCount;

    @TableField("page_view_count")
    private Long pageViewCount;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
