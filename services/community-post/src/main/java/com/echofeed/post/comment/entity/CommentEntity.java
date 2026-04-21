package com.echofeed.post.comment.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

/**
 * 社区评论与多级回复主表持久化实体（对应 {@code tbl_community_comments}）。
 */
@Data
@TableName("tbl_community_comments")
public class CommentEntity {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String scene;

    @TableField("post_id")
    private Long postId;

    @TableField("parent_id")
    private Long parentId;

    @TableField("root_id")
    private Long rootId;

    private Integer level;

    @TableField("author_id")
    private Long authorId;

    @TableField("author_space_id")
    private Long authorSpaceId;

    @TableField("author_name")
    private String authorName;

    @TableField("author_space_name")
    private String authorSpaceName;

    @TableField("author_avatar_url")
    private String authorAvatarUrl;

    @TableField("is_anonymous")
    private Boolean anonymous;

    @TableField("anonymous_no")
    private Long anonymousNo;

    @TableField("anonymous_nickname")
    private String anonymousNickname;

    @TableField("anonymous_avatar_key")
    private String anonymousAvatarKey;

    private String content;

    @TableField("client_request_id")
    private String clientRequestId;

    @TableField("request_hash")
    private String requestHash;

    private Integer status;

    @TableField("manage_version")
    private Long manageVersion;

    @TableField("published_at")
    private Long publishedAt;

    @TableField("selected_at")
    private Long selectedAt;

    @TableField("deleted_at")
    private Long deletedAt;

    @TableField("deleted_by")
    private Long deletedBy;

    @TableField("is_featured")
    private Boolean featured;

    @TableField("first_featured_at")
    private OffsetDateTime firstFeaturedAt;

    @TableField("first_featured_month")
    private LocalDate firstFeaturedMonth;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    private Integer deleted;
}
