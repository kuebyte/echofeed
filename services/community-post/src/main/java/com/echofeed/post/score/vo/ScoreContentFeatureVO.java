package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 内容精选元数据与实时累计积分视图 VO（替代原持久层投影行上的 Jackson 注解）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ScoreContentFeatureVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("is_featured")
    private boolean featured;

    @JsonProperty("first_featured_at")
    private Instant firstFeaturedAt;

    @JsonProperty("total_points")
    private int totalPoints;
}
