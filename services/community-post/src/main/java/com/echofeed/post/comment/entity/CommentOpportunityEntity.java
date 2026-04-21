package com.echofeed.post.comment.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 精选频道单人单帖一次性发表机会终态账本表持久化实体（对应 {@code tbl_community_comment_opportunities}）。
 */
@Data
@TableName("tbl_community_comment_opportunities")
public class CommentOpportunityEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String scene;

    @TableField("post_id")
    private Long postId;

    @TableField("user_id")
    private Long userId;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
