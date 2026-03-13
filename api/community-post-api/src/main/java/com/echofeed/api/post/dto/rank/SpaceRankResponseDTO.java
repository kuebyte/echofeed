package com.echofeed.api.post.dto.rank;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 月度贡献排行榜首页响应 DTO（对应 {@code GET /api/v1/community/contribution-rank}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpaceRankResponseDTO {

    /**
     * 榜单发布状态（如 ready / pending）
     */
    @JsonProperty("status")
    private String status;

    /**
     * 当前查询月份（YYYY-MM）
     */
    @JsonProperty("month")
    private String month;

    /**
     * 可选历史月份列表
     */
    @JsonProperty("months")
    @Builder.Default
    private List<String> months = new ArrayList<>();

    /**
     * 榜单快照发布时间字符串
     */
    @JsonProperty("published_at")
    private String publishedAt;

    /**
     * 是否经过人工修订
     */
    @JsonProperty("revised")
    private boolean revised;

    /**
     * 排名前三的空间列表
     */
    @JsonProperty("top_spaces")
    @Builder.Default
    private List<RankedSpaceDTO> topSpaces = new ArrayList<>();

    /**
     * 当前用户所属空间摘要（无主空间时为 null）
     */
    @JsonProperty("my_space")
    private MySpaceRankDTO mySpace;

    /**
     * 当前用户是否无归属空间
     */
    @JsonProperty("no_space")
    private boolean noSpace;
}
