package com.echofeed.post.score.entity;

import lombok.Data;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * 评论计分所需的只读字段投影（直接读取 {@code tbl_community_comments} 表，不依赖评论子域模型）。
 */
@Data
public class ScoreCommentRow {

    private Long id;
    private String scene;
    private Long postId;
    private Long authorId;
    private String authorName;
    private Long authorSpaceId;
    private String authorSpaceName;
    private Boolean isAnonymous;
    private Integer status;
    private Integer deleted;
    private Long publishedAt;
    private Long deletedAt;
    /**
     * 评论表 {@code updated_at} 为无时区 TIMESTAMP，应用层统一写入 UTC。
     */
    private LocalDateTime updatedAt;
    private Boolean isFeatured;
    private Instant firstFeaturedAt;

    public boolean isAnonymous() {
        return Boolean.TRUE.equals(isAnonymous);
    }

    public boolean isFeatured() {
        return Boolean.TRUE.equals(isFeatured);
    }
}
