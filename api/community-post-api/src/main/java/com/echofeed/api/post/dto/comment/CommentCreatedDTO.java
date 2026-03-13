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
 * 发布评论成功或幂等重放响应 DTO（对应 {@code POST /internal/v1/community/comments}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CommentCreatedDTO {

    /**
     * 是否匿名发布（发现流输出）
     */
    @JsonProperty("isAnonymous")
    private Boolean anonymous;

    /**
     * 匿名序号（发现流匿名评论输出）
     */
    @JsonProperty("anonymousNo")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String anonymousNo;

    /**
     * 完整评论展示视图（发现流输出）
     */
    @JsonProperty("comment")
    private CommentViewDTO comment;

    /**
     * 新建评论主键 ID
     */
    @JsonProperty("commentId")
    @JsonStringId
    private Long commentId;

    /**
     * 所属帖子 ID
     */
    @JsonProperty("postId")
    @JsonStringId
    private Long postId;

    /**
     * 父评论 ID（一级评论为 0）
     */
    @JsonProperty("parentId")
    @JsonStringId
    private Long parentId;

    /**
     * 根评论 ID
     */
    @JsonProperty("rootId")
    @JsonStringId
    private Long rootId;

    /**
     * 评论层级
     */
    @JsonProperty("level")
    private int level;

    /**
     * 评论发布状态
     */
    @JsonProperty("status")
    private String status;

    /**
     * 创建时间戳（Unix 秒）
     */
    @JsonProperty("createdAt")
    private long createdAt;

    /**
     * 发布生效时间戳（Unix 秒）
     */
    @JsonProperty("publishedAt")
    private long publishedAt;

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 精选场景评论机会状态（精选流输出）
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
