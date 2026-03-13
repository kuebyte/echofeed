package com.echofeed.api.post.dto.comment;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 帖子评论列表统一响应 DTO（对应 {@code GET /internal/v1/community/comments}）。
 * <p>
 * 完整覆盖发现流双向分页字段（{@code hasBefore}/{@code beforeCursor}/{@code hasAfter}/{@code afterCursor}）
 * 与精选流单向分页字段（{@code hasMore}/{@code nextCursor}），并通过扩展字段映射保留无损兼容。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommentListResponse {

    /**
     * 业务场景名称（discover / featured）
     */
    @JsonProperty("scene")
    @Builder.Default
    private String scene = "";

    /**
     * 顶部统计摘要信息
     */
    @JsonProperty("summary")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private CommentPageSummaryDTO summary;

    /**
     * 排序上下文令牌
     */
    @JsonProperty("rankingContext")
    @Builder.Default
    private String rankingContext = "";

    /**
     * 当前页评论列表
     */
    @JsonProperty("items")
    @Builder.Default
    private List<CommentViewDTO> items = new ArrayList<>();

    /**
     * 发现流：是否存在上一页
     */
    @JsonProperty("hasBefore")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean hasBefore;

    /**
     * 发现流：上一页游标
     */
    @JsonProperty("beforeCursor")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String beforeCursor;

    /**
     * 发现流：是否存在下一页
     */
    @JsonProperty("hasAfter")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean hasAfter;

    /**
     * 发现流：下一页游标
     */
    @JsonProperty("afterCursor")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String afterCursor;

    /**
     * 精选流：是否还有更多数据
     */
    @JsonProperty("hasMore")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean hasMore;

    /**
     * 精选流：下一页游标
     */
    @JsonProperty("nextCursor")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String nextCursor;

    /**
     * 扩展字段容器
     */
    @JsonIgnore
    @Builder.Default
    private Map<String, Object> extraFields = new LinkedHashMap<>();

    @JsonAnyGetter
    public Map<String, Object> any() {
        return extraFields == null ? Collections.emptyMap() : extraFields;
    }

    @JsonAnySetter
    public void putExtraField(String key, Object value) {
        if (this.extraFields == null) {
            this.extraFields = new LinkedHashMap<>();
        }
        this.extraFields.put(key, value);
    }
}
