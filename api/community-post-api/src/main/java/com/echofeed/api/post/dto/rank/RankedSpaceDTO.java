package com.echofeed.api.post.dto.rank;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 排名前三的空间/圈子月度贡献摘要 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class RankedSpaceDTO {

    /**
     * 排名位次（1~3）
     */
    @JsonProperty("rank")
    private int rank;

    /**
     * 空间主键 ID
     */
    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    /**
     * 空间名称
     */
    @JsonProperty("space_name")
    private String spaceName;

    /**
     * 月度总贡献积分
     */
    @JsonProperty("score")
    private int score;

    /**
     * 参与贡献的创作者人数
     */
    @JsonProperty("creator_count")
    private int creatorCount;
}
