package com.echofeed.post.entity;

import lombok.Data;

import java.util.List;

/**
 * 看板 SQL 下推联合查询投影行（{@code posts LEFT JOIN post_statistics}，消除全量内存排序截断）。
 */
@Data
public class PostDashboardRow {

    private Long id;
    private String title;
    private List<Integer> targetAudience;
    private Short contentSource;
    private String sourceSpace;
    private String sourceAuthor;
    private Integer realLikeCount;
    private Long publishedAt;
    private Long createdAt;

    private Long exposureCount;
    private Long validViewCount;
    private Long finishReadCount;
    private Long pageViewCount;
}
