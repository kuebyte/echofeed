package com.echofeed.api.post.dto.comment;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 评论列表顶部摘要视图 DTO（同时兼容发现流 {@code CommentPageSummary} 与精选流 {@code CommentSummaryItem} 字段）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CommentPageSummaryDTO {

    /**
     * 帖子主键 ID（精选场景存在）
     */
    @JsonProperty("postId")
    @JsonStringId
    private Long postId;

    /**
     * 帖子评论状态（精选场景存在）
     */
    @JsonProperty("status")
    private String status;

    /**
     * 公开可见评论总数
     */
    @JsonProperty("publicCommentCount")
    private Long publicCommentCount;

    /**
     * 公开可见根评论数
     */
    @JsonProperty("publicRootCount")
    private Long publicRootCount;

    /**
     * 当前是否允许发布评论
     */
    @JsonProperty("submitEnabled")
    private Boolean submitEnabled;

    /**
     * 帖子评论开关状态
     */
    @JsonProperty("commentsEnabled")
    private Boolean commentsEnabled;

    /**
     * 公开评论总数兼容字段
     */
    @JsonProperty("publicCount")
    private Long publicCount;

    /**
     * 当前用户可见评论数
     */
    @JsonProperty("visibleCount")
    private Long visibleCount;

    /**
     * 精选场景评论机会信息
     */
    @JsonProperty("opportunity")
    private CommentOpportunityDTO opportunity;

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
