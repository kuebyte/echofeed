package com.echofeed.post.comment.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 站内互动提醒收件箱表持久化实体（对应 {@code tbl_community_interaction_reminders}）。
 */
@Data
@TableName("tbl_community_interaction_reminders")
public class InteractionReminderEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String scene;

    private String type;

    @TableField("recipient_id")
    private Long recipientId;

    @TableField("actor_id")
    private Long actorId;

    @TableField("post_id")
    private Long postId;

    @TableField("source_comment_id")
    private Long sourceCommentId;

    @TableField("parent_comment_id")
    private Long parentCommentId;

    @TableField("root_comment_id")
    private Long rootCommentId;

    @TableField("actor_name")
    private String actorName;

    @TableField("actor_is_anonymous")
    private Boolean actorAnonymous;

    @TableField("actor_anonymous_no")
    private Long actorAnonymousNo;

    @TableField("read_at")
    private Long readAt;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    private Integer deleted;
}
