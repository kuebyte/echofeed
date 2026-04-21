package com.echofeed.post.comment.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

/**
 * 频道级评论全局开关与匿名策略表持久化实体（对应 {@code tbl_community_comment_scene_settings}）。
 */
@Data
@TableName("tbl_community_comment_scene_settings")
public class CommentSceneSettingEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String scene;

    private Boolean enabled;

    @TableField("new_anonymous_enabled")
    private Boolean newAnonymousEnabled;

    @TableField("anonymous_first_enabled_at")
    private OffsetDateTime anonymousFirstEnabledAt;

    private Long version;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    private Integer deleted;
}
