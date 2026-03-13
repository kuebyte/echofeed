package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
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
import java.util.List;
import java.util.Map;

/**
 * 评论精准定位响应 DTO（对应 {@code GET /internal/v1/community/comments/locate}）。
 * <p>
 * 完整覆盖发现流（{@code scene}/{@code targetCommentId}/{@code rootCommentId}/{@code pathIds}/{@code segments}/{@code replyTo}）
 * 与精选流（{@code targetStatus}/{@code before}/{@code target}/{@code after}）双场景输出。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CommentLocateResultDTO {

    /**
     * 业务场景名称（发现流返回）
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 目标评论定位状态（如 found / target_unavailable）
     */
    @JsonProperty("targetStatus")
    private String targetStatus;

    /**
     * 目标评论主键 ID
     */
    @JsonProperty("targetCommentId")
    @JsonStringId
    private Long targetCommentId;

    /**
     * 所属根评论主键 ID
     */
    @JsonProperty("rootCommentId")
    @JsonStringId
    private Long rootCommentId;

    /**
     * 排序上下文令牌
     */
    @JsonProperty("rankingContext")
    private String rankingContext;

    /**
     * 从根评论到目标评论的路径 ID 列表（发现流）
     */
    @JsonProperty("pathIds")
    @JsonStringIdList
    private List<Long> pathIds;

    /**
     * 分段上下文窗口列表（发现流）
     */
    @JsonProperty("segments")
    private List<CommentSegmentDTO> segments;

    /**
     * 被回复目标信息（发现流）
     */
    @JsonProperty("replyTo")
    private CommentReplyToDTO replyTo;

    /**
     * 目标评论之前的上下文列表（精选流）
     */
    @JsonProperty("before")
    private List<CommentViewDTO> before;

    /**
     * 目标评论详情（精选流）
     */
    @JsonProperty("target")
    private CommentViewDTO target;

    /**
     * 目标评论之后的上下文列表（精选流）
     */
    @JsonProperty("after")
    private List<CommentViewDTO> after;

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
