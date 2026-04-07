package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 标签分类实体（映射 {@code tag_categories} 表）。
 */
@Data
@TableName("tag_categories")
public class TagCategoryEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    @TableField("content_source")
    private Short contentSource;

    @TableField("target_audience")
    private Short targetAudience;

    @TableField("sort_order")
    private Short sortOrder;

    @TableField("is_deleted")
    private Boolean isDeleted;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;
}
