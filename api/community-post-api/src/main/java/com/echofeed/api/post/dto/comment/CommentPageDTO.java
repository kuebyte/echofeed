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
 * 评论双向游标分页视图 DTO（用于回复列表 {@code /comments/replies} 与二级回复预览窗口 {@code repliesPreview}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommentPageDTO {

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    @Builder.Default
    private String scene = "";

    /**
     * 可选顶部摘要信息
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
     * 是否存在更早/上一页数据
     */
    @JsonProperty("hasBefore")
    private boolean hasBefore;

    /**
     * 上一页游标
     */
    @JsonProperty("beforeCursor")
    private String beforeCursor;

    /**
     * 是否存在更多/下一页数据
     */
    @JsonProperty("hasAfter")
    private boolean hasAfter;

    /**
     * 下一页游标
     */
    @JsonProperty("afterCursor")
    private String afterCursor;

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
