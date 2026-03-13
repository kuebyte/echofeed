package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 发布评论或回复请求体（对应 {@code POST /internal/v1/community/comments}）。
 * <p>
 * 评论幂等键位于请求体 {@code clientRequestId} 字段（精选频道可省略），不通过 {@code X-Idempotency-Key} 请求头传递。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CreateCommentRequest {

    /**
     * 目标帖子主键 ID
     */
    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须为正整数")
    @JsonProperty("postId")
    @JsonStringId
    private Long postId;

    /**
     * 父评论 ID（一级评论传 0 或省略）
     */
    @PositiveOrZero(message = "parentId 不能为负数")
    @JsonProperty("parentId")
    @JsonStringId
    private Long parentId;

    /**
     * 评论文本内容
     */
    @NotBlank(message = "content 不能为空")
    @JsonProperty("content")
    private String content;

    /**
     * 客户端请求幂等号（discover 场景必填，featured 场景可选）
     */
    @JsonProperty("clientRequestId")
    private String clientRequestId;

    /**
     * 是否匿名发布评论
     */
    @JsonProperty("isAnonymous")
    private Boolean anonymous;

    /**
     * 扩展字段容器（保留未来新增协议字段）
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
