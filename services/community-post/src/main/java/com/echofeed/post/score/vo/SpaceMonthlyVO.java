package com.echofeed.post.score.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端空间月度贡献榜响应 VO（POST /api/admin/v1/community/contribution/monthly）。
 */
@Data
public class SpaceMonthlyVO {

    @JsonProperty("status")
    private String status;

    @JsonProperty("start_month")
    private String startMonth = "";

    @JsonProperty("cutoff_at")
    private long cutoffAt;

    @JsonProperty("published_at")
    private long publishedAt;

    @JsonProperty("revised")
    private boolean revised;

    @JsonProperty("delayed")
    private boolean delayed;

    @JsonProperty("total")
    private long total;

    @JsonProperty("list")
    private List<SpaceMonthlyItemVO> list = new ArrayList<>();
}
