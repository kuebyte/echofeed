package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 多场景帖子置顶策略实体（映射 {@code tbl_post_scene_pins} 表）。
 */
@Data
@TableName("tbl_post_scene_pins")
public class PostScenePinEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String scene;

    @TableField("post_record_id")
    private Long postRecordId;

    /**
     * 置顶类型：1=强置顶(strong) 2=优质加权置顶(quality)
     */
    @TableField("pin_type")
    private Short pinType;

    @TableField("pinned_at")
    private Long pinnedAt;

    @TableField("expire_at")
    private Long expireAt;

    @TableField("operator_id")
    private Long operatorId;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
