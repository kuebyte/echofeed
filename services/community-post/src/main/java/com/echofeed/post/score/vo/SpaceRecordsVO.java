package com.echofeed.post.score.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端月度贡献积分明细响应 VO（POST /api/admin/v1/community/contribution/records）。
 */
@Data
public class SpaceRecordsVO {

    @JsonProperty("status")
    private String status;

    @JsonProperty("start_month")
    private String startMonth = "";

    @JsonProperty("cutoff_at")
    private long cutoffAt;

    @JsonProperty("net_points")
    private int netPoints;

    @JsonProperty("total")
    private long total;

    @JsonProperty("list")
    private List<SpaceRecordVO> list = new ArrayList<>();
}
