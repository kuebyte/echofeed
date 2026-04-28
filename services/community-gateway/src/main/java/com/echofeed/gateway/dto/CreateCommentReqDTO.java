package com.echofeed.gateway.dto;

import io.github.kuebyte.base.core.json.StringIdSerializer;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 发布评论或回复网关请求体（对应 {@code POST /api/v1/community/comments}，严格 64 位 StringID 校验并保留未知扩展字段透传）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateCommentReqDTO {

    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须为正整数")
    @JsonProperty("postId")
    @JsonSerialize(using = StringIdSerializer.class)
    @JsonDeserialize(using = StrictCanonicalIdDeserializer.class)
    private Long postId;

    @PositiveOrZero(message = "parentId 不能为负数")
    @JsonProperty("parentId")
    @JsonSerialize(using = StringIdSerializer.class)
    @JsonDeserialize(using = StrictCanonicalIdDeserializer.class)
    private Long parentId;

    @NotBlank(message = "content 不能为空")
    @JsonProperty("content")
    private String content;

    @JsonProperty("clientRequestId")
    private String clientRequestId;

    @JsonProperty("isAnonymous")
    private Boolean anonymous;

    /**
     * 未知扩展字段容器（保持对未来新增评论协议字段的无损透传）
     */
    @JsonIgnore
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
