package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 排名前三的空间/圈子月度贡献摘要 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RankedSpaceVO {

    @JsonProperty("rank")
    private int rank;

    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    @JsonProperty("space_name")
    private String spaceName;

    @JsonProperty("score")
    private int score;

    @JsonProperty("creator_count")
    private int creatorCount;
}
