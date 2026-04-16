package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 管理端空间月度贡献汇总单行 VO（rank 为 null 表示 0 分空间或排除空间）。
 */
@Data
public class SpaceMonthlyItemVO {

    @JsonProperty("rank")
    private Integer rank;

    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    @JsonProperty("space_name")
    private String spaceName = "";

    @JsonProperty("total_points")
    private int totalPoints;

    @JsonProperty("post_base")
    private int postBase;

    @JsonProperty("post_featured")
    private int postFeatured;

    @JsonProperty("comment_base")
    private int commentBase;

    @JsonProperty("comment_featured")
    private int commentFeatured;

    @JsonProperty("contributor_count")
    private int contributorCount;

    @JsonProperty("featured_post_count")
    private int featuredPostCount;
}
