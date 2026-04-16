package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 空间贡献明细中的单个创作者排名条目 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreatorScoreItemVO {

    @JsonProperty("rank")
    private int rank;

    @JsonProperty("creator_id")
    @JsonStringId
    private Long creatorId;

    @JsonProperty("creator_name")
    private String creatorName;

    @JsonProperty("score")
    private int score;
}
