package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前登录用户所属空间的月度贡献摘要 VO。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MySpaceRankVO {

    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    @JsonProperty("space_name")
    private String spaceName;

    @JsonProperty("score")
    private int score;
}
