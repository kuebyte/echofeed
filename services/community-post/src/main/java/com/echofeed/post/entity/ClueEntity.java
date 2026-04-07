package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.kuebyte.base.mybatis.typehandler.LongListJsonbTypeHandler;
import io.github.kuebyte.base.mybatis.typehandler.StringListJsonbTypeHandler;
import lombok.Data;

import java.util.List;

/**
 * 社区投稿与选题线索实体（映射 {@code post_submission_clues} 表）。
 */
@Data
@TableName(value = "post_submission_clues", autoResultMap = true)
public class ClueEntity {

    @TableId(type = IdType.INPUT)
    private Long id;

    @TableField(value = "intent_tags", typeHandler = LongListJsonbTypeHandler.class)
    private List<Long> intentTags;

    private String description;

    @TableField(value = "images", typeHandler = StringListJsonbTypeHandler.class)
    private List<String> images;

    @TableField("contact_type")
    private Short contactType;

    @TableField("contact_value")
    private String contactValue;

    private Short status;

    @TableField("operator_id")
    private Long operatorId;

    private String operator;

    @TableField("operator_note")
    private String operatorNote;

    @TableField("content_source")
    private Short contentSource;

    @TableField("source_user_id")
    private Long sourceUserId;

    @TableField("author_name")
    private String authorName;

    @TableField("space_name")
    private String spaceName;

    @TableField("anonymous_enabled")
    private Boolean anonymousEnabled;

    @TableField("linked_post_id")
    private Long linkedPostId;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
