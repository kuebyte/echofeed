package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * C 端空间贡献明细响应 VO（GET /api/v1/community/contribution-rank/space-detail）。
 */
@Data
public class SpaceDetailVO {

    @JsonProperty("status")
    private String status;

    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    @JsonProperty("space_name")
    private String spaceName = "";

    @JsonProperty("month")
    private String month;

    @JsonProperty("score")
    private int score;

    @JsonProperty("featured_post_count")
    private int featuredPostCount;

    @JsonProperty("creator_total")
    private long creatorTotal;

    @JsonProperty("creators")
    private List<CreatorScoreItemVO> creators = new ArrayList<>();

    @JsonProperty("next_cursor")
    private String nextCursor;
}
