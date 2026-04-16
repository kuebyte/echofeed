package com.echofeed.post.score.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端单条内容积分明细响应 VO（POST /api/admin/v1/community/score/records）。
 */
@Data
public class ScoreRecordsVO {

    @JsonProperty("total_points")
    private int totalPoints;

    @JsonProperty("total")
    private long total;

    @JsonProperty("list")
    private List<ScoreOperationVO> list = new ArrayList<>();
}
