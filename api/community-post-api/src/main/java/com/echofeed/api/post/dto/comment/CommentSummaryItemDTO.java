package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单帖评论摘要统计条目 DTO（用于批量评论摘要与精选列表摘要头部）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CommentSummaryItemDTO {

    /**
     * 帖子主键 ID
     */
    @JsonProperty("postId")
    @JsonStringId
    private Long postId;

    /**
     * 帖子评论状态（如 available / post_unavailable）
     */
    @JsonProperty("status")
    private String status;

    /**
     * 公开可见评论总数
     */
    @JsonProperty("publicCommentCount")
    private Long publicCommentCount;

    /**
     * 公开可见一级根评论数
     */
    @JsonProperty("publicRootCount")
    private Long publicRootCount;

    /**
     * 当前是否允许提交新评论
     */
    @JsonProperty("submitEnabled")
    private Boolean submitEnabled;

    /**
     * 帖子级评论功能是否开启
     */
    @JsonProperty("commentsEnabled")
    private Boolean commentsEnabled;

    /**
     * 公开评论总数兼容字段
     */
    @JsonProperty("publicCount")
    private Long publicCount;

    /**
     * 当前用户可见评论数（精选场景按需返回）
     */
    @JsonProperty("visibleCount")
    private Long visibleCount;

    /**
     * 精选场景评论机会状态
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
