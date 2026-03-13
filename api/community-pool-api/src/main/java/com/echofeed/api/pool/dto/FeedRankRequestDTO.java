package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 内部 Feed 多因子排序与会话分页请求体（对应 {@code POST /internal/v1/community/feed/rank}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class FeedRankRequestDTO {

    /**
     * 业务场景（discover / featured）
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 当前查看用户 ID（游客可为 0 或 null）
     */
    @JsonProperty("user_id")
    @JsonStringId
    private Long userId;

    /**
     * 分页去重会话 ID
     */
    @JsonProperty("session_id")
    private String sessionId;

    /**
     * 页码下标（从 0 开始）
     */
    @Min(value = 0, message = "page_index 不能小于 0")
    @JsonProperty("page_index")
    private int pageIndex;

    /**
     * 单页返回条数（1~200）
     */
    @Min(value = 1, message = "page_size 必须大于等于 1")
    @Max(value = 200, message = "page_size 不能大于 200")
    @JsonProperty("page_size")
    @Builder.Default
    private int pageSize = 20;

    /**
     * 召回候选集上限
     */
    @Min(value = 1, message = "candidate_limit 必须大于等于 1")
    @Max(value = 2000, message = "candidate_limit 不能大于 2000")
    @JsonProperty("candidate_limit")
    @Builder.Default
    private int candidateLimit = 200;

    /**
     * 是否在响应中输出排序拆解调试信息
     */
    @JsonProperty("debug")
    private boolean debug;
}
