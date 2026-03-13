package com.echofeed.api.post.dto.rank;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 指定空间月度贡献创作者明细响应 DTO（对应 {@code GET /api/v1/community/contribution-rank/space-detail}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpaceDetailResponseDTO {

    /**
     * 明细快照状态
     */
    @JsonProperty("status")
    private String status;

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
    @Builder.Default
    private String spaceName = "";

    /**
     * 查询月份（YYYY-MM）
     */
    @JsonProperty("month")
    private String month;

    /**
     * 空间当月总积分
     */
    @JsonProperty("score")
    private int score;

    /**
     * 空间当月精选帖子数量
     */
    @JsonProperty("featured_post_count")
    private int featuredPostCount;

    /**
     * 参与贡献的创作者总数
     */
    @JsonProperty("creator_total")
    private long creatorTotal;

    /**
     * 当前页创作者贡献列表
     */
    @JsonProperty("creators")
    @Builder.Default
    private List<CreatorScoreItemDTO> creators = new ArrayList<>();

    /**
     * 下一页游标（为空表示已到末尾）
     */
    @JsonProperty("next_cursor")
    private String nextCursor;
}
