package com.echofeed.post.score.entity;

import lombok.Data;

import java.time.Instant;
import java.util.List;

/**
 * 帖子计分所需的只读字段投影（直接读取 {@code posts} 表，不依赖帖子子域模型）。
 */
@Data
public class ScorePostRow {

    private Long id;
    private Integer contentSource;
    private List<Integer> targetAudience;
    private Long contributorUserId;
    private String sourceAuthor;
    private Long sourceSpaceId;
    private String sourceSpace;
    private Boolean anonymousEnabled;
    private Boolean isDeleted;
    private Integer status;
    private Long publishedAt;
    private Long updatedAt;
    private Boolean isFeatured;
    private Instant firstFeaturedAt;

    public boolean isAnonymousEnabled() {
        return Boolean.TRUE.equals(anonymousEnabled);
    }

    public boolean isDeleted() {
        return Boolean.TRUE.equals(isDeleted);
    }

    public boolean isFeatured() {
        return Boolean.TRUE.equals(isFeatured);
    }
}
