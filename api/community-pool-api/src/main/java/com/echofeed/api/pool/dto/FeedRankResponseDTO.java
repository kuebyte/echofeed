package com.echofeed.api.pool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 内部 Feed 排序与分页去重结果响应体（对应 {@code POST /internal/v1/community/feed/rank}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class FeedRankResponseDTO {

    /**
     * 实际执行的业务场景
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 当前分页会话 ID
     */
    @JsonProperty("session_id")
    private String sessionId;

    /**
     * 当前页码下标
     */
    @JsonProperty("page_index")
    private int pageIndex;

    /**
     * 当前每页大小
     */
    @JsonProperty("page_size")
    private int pageSize;

    /**
     * 是否还有下一页
     */
    @JsonProperty("has_more")
    private boolean hasMore;

    /**
     * 本次会话总候选条数
     */
    @JsonProperty("total")
    private int total;

    /**
     * 是否触发降级路径
     */
    @JsonProperty("degraded")
    private boolean degraded;

    /**
     * 当前页精排结果列表
     */
    @JsonProperty("list")
    private List<RankedPostItemDTO> list;

    /**
     * 排序分项调试信息（仅 debug=true 时返回）
     */
    @JsonProperty("debug_info")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private List<ScoreComponentsDTO> debugInfo;
}
