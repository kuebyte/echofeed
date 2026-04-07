package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 发帖与运营卡片模板组实体（映射 {@code template_groups} 表，主键由分布式发号器生成）。
 */
@Data
@TableName("template_groups")
public class TemplateGroupEntity {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String name;

    @TableField("target_audience")
    private Long targetAudience;

    private Long status;

    @TableField("created_by")
    private Long createdBy;

    @TableField("updated_by")
    private Long updatedBy;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;

    @TableField("is_deleted")
    private Boolean isDeleted;
}
