package com.echofeed.post.score.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 管理端月度空间贡献汇总与月度积分明细查询公共请求 DTO。
 */
@Data
public class ContributionMonthReqDTO {

    /**
     * 查询月份（YYYY-MM，留空默认当月）
     */
    @Size(max = 16, message = "invalid month")
    @JsonProperty("month")
    private String month;

    /**
     * 按空间 ID 精准筛选（可选）
     */
    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    /**
     * 按空间名称关键词模糊筛选（可选）
     */
    @Size(max = 128, message = "space_name too long")
    @JsonProperty("space_name")
    private String spaceName;

    /**
     * 内容类型筛选（可选：0 或空表示全部，1=帖子，2=评论）
     */
    @Min(value = 0, message = "invalid content_type")
    @Max(value = 2, message = "invalid content_type")
    @JsonProperty("content_type")
    private Integer contentType;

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
