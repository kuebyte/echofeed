package com.echofeed.post.comment.entity.projection;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 管理端评论列表 XML 筛选参数对象。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminCommentQueryParam {

    private String scene;
    private long snapshotId;
    private String status;
    private String escapedCommentKeyword;
    private String escapedPostKeyword;
    private Boolean isFeatured;
    private long userId;
    private long spaceId;
    private LocalDateTime createdFromUtc;
    private LocalDateTime createdToUtc;
    private int audience;
    private int limit;
    private int offset;

    public boolean isFeaturedScene() {
        return "featured".equals(scene);
    }
}
