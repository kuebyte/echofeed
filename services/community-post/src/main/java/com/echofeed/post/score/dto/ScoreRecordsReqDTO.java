package com.echofeed.post.score.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 管理端单条内容积分明细查询请求 DTO（POST /api/admin/v1/community/score/records）。
 */
@Data
public class ScoreRecordsReqDTO {

    /**
     * 内容类型：1=帖子，2=评论
     */
    @NotNull(message = "invalid content_type")
    @Min(value = 1, message = "invalid content_type")
    @Max(value = 2, message = "invalid content_type")
    @JsonProperty("content_type")
    private Integer contentType;

    /**
     * 内容主键 ID
     */
    @NotNull(message = "invalid content_id")
    @Positive(message = "invalid content_id")
    @JsonProperty("content_id")
    @JsonStringId
    private Long contentId;

    /**
     * 页码（可选，默认 1）
     */
    @JsonProperty("page")
    private Integer page;

    /**
     * 每页条数（可选，默认 20，最大 100）
     */
    @JsonProperty("page_size")
    private Integer pageSize;
}
