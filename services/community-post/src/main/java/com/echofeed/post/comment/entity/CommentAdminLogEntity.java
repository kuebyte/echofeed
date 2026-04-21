package com.echofeed.post.comment.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.kuebyte.base.mybatis.typehandler.RawJsonbStringTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评论管理操作审计日志表持久化实体（对应 {@code tbl_community_comment_admin_logs}）。
 */
@Data
@TableName(value = "tbl_community_comment_admin_logs", autoResultMap = true)
public class CommentAdminLogEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String scene;

    private String scope;

    private String action;

    @TableField("post_id")
    private Long postId;

    @TableField("comment_id")
    private Long commentId;

    @TableField("operator_id")
    private Long operatorId;

    @TableField("operator_name")
    private String operatorName;

    @TableField("old_pinned_id")
    private Long oldPinnedId;

    @TableField("new_pinned_id")
    private Long newPinnedId;

    @TableField("client_request_id")
    private String clientRequestId;

    @TableField(value = "before_state", typeHandler = RawJsonbStringTypeHandler.class)
    private String beforeState;

    @TableField(value = "after_state", typeHandler = RawJsonbStringTypeHandler.class)
    private String afterState;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    private Integer deleted;
}
