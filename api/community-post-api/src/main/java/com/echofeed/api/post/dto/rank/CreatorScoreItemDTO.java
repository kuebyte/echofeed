package com.echofeed.api.post.dto.rank;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 空间贡献明细中的单个创作者排名条目 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreatorScoreItemDTO {

    /**
     * 空间内创作者排名
     */
    @JsonProperty("rank")
    private int rank;

    /**
     * 创作者用户 ID
     */
    @JsonProperty("creator_id")
    @JsonStringId
    private Long creatorId;

    /**
     * 创作者名称
     */
    @JsonProperty("creator_name")
    private String creatorName;

    /**
     * 创作者当月贡献积分
     */
    @JsonProperty("score")
    private int score;
}
