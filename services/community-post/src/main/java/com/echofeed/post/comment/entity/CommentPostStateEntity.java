package com.echofeed.post.comment.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 帖子级评论统计、置顶与匿名编号分配状态表持久化实体（对应 {@code tbl_community_comment_post_states}）。
 */
@Data
@TableName("tbl_community_comment_post_states")
public class CommentPostStateEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String scene;

    @TableField("post_id")
    private Long postId;

    @TableField("public_comment_count")
    private Long publicCommentCount;

    @TableField("public_root_count")
    private Long publicRootCount;

    @TableField("pinned_comment_id")
    private Long pinnedCommentId;

    @TableField("last_allocated_no")
    private Long lastAllocatedNo;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    private Integer deleted;
}
