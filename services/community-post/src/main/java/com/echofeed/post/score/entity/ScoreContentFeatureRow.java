package com.echofeed.post.score.entity;

import lombok.Data;

import java.time.Instant;

/**
 * 内容精选元数据与实时累计积分只读投影（纯持久层查询载体，不含任何序列化契约注解）。
 */
@Data
public class ScoreContentFeatureRow {

    private Long id;
    private Boolean isFeatured;
    private Instant firstFeaturedAt;
    private Integer totalPoints;

    public boolean isFeatured() {
        return Boolean.TRUE.equals(isFeatured);
    }
}
