package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 发帖模板组子条目实体（映射 {@code template_items} 表，主键由分布式发号器生成）。
 */
@Data
@TableName("template_items")
public class TemplateItemEntity {

    @TableId(type = IdType.INPUT)
    private Long id;

    @TableField("template_group_id")
    private Long templateGroupId;

    @TableField("image_url")
    private String imageUrl;

    @TableField("sort_order")
    private Long sortOrder;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField("is_deleted")
    private Boolean isDeleted;
}
