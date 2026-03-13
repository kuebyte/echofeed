package com.echofeed.api.post.dto.rank;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前登录用户所属空间的月度贡献摘要 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class MySpaceRankDTO {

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
     * 当前空间月度积分
     */
    @JsonProperty("score")
    private int score;
}
