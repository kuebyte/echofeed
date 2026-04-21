package com.echofeed.post.comment.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评论高频计数扩展表持久化实体（对应 {@code tbl_community_comment_ext}）。
 */
@Data
@TableName("tbl_community_comment_ext")
public class CommentExtEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String scene;

    @TableField("comment_id")
    private Long commentId;

    @TableField("post_id")
    private Long postId;

    @TableField("direct_reply_count")
    private Long directReplyCount;

    @TableField("like_count")
    private Long likeCount;

    @TableField("like_reached_at")
    private LocalDateTime likeReachedAt;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    private Integer deleted;
}
