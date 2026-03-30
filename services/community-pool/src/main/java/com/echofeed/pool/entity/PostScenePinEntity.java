package com.echofeed.pool.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 多场景帖子置顶策略实体（对齐 PostgreSQL {@code tbl_post_scene_pins} 表）。
 */
@Data
@TableName("tbl_post_scene_pins")
public class PostScenePinEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String scene;
    private Long postRecordId;
    /** 1=强置顶(strong) 2=优质加权置顶(quality) */
    private Short pinType;
    private Long pinnedAt;
    private Long expireAt;
    private Long operatorId;

    @TableField(fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
