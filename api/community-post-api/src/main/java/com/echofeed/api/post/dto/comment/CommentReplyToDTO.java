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
 * 评论被回复目标展示视图 DTO（匿名目标省略 {@code userId} 并携带 {@code isAnonymous}/{@code anonymousNo}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CommentReplyToDTO {

    /**
     * 被回复目标是否为匿名评论
     */
    @JsonProperty("isAnonymous")
    private Boolean anonymous;

    /**
     * 匿名序号（仅匿名目标返回）
     */
    @JsonProperty("anonymousNo")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String anonymousNo;

    /**
     * 被回复评论是否为本人发表
     */
    @JsonProperty("isSelf")
    private Boolean self;

    /**
     * 被回复作者头像
     */
    @JsonProperty("avatar")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String avatar;

    /**
     * 被回复评论主键 ID
     */
    @JsonProperty("commentId")
    @JsonStringId
    private Long commentId;

    /**
     * 被回复作者用户 ID（匿名目标省略）
     */
    @JsonProperty("userId")
    @JsonStringId
    private Long userId;

    /**
     * 被回复作者展示名称
     */
    @JsonProperty("displayName")
    private String displayName;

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
