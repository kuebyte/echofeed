package com.echofeed.pool.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 帖子行为统计汇总实体（对齐 PostgreSQL {@code post_statistics} 表）。
 */
@Data
@TableName("post_statistics")
public class PostStatisticsEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long postId;
    private Long validViewCount;
    private Long finishReadCount;
    private Long exposureCount;
    private Long pageViewCount;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
