package com.echofeed.post.score.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * C 端月度贡献榜首页响应 VO（GET /api/v1/community/contribution-rank）。
 */
@Data
public class SpaceRankVO {

    @JsonProperty("status")
    private String status;

    @JsonProperty("month")
    private String month;

    @JsonProperty("months")
    private List<String> months = new ArrayList<>();

    @JsonProperty("published_at")
    private String publishedAt;

    @JsonProperty("revised")
    private boolean revised;

    @JsonProperty("top_spaces")
    private List<RankedSpaceVO> topSpaces = new ArrayList<>();

    @JsonProperty("my_space")
    private MySpaceRankVO mySpace;

    @JsonProperty("no_space")
    private boolean noSpace;
}
