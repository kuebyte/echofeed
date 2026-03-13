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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 站内互动提醒行为者展示视图 DTO（遵循匿名白名单与扩展字段保留规则）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CommentReminderActorDTO {

    /**
     * 行为者头像（匿名场景为固定匿名头像标识）
     */
    @JsonProperty("avatar")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String avatar;

    /**
     * 行为者展示名称
     */
    @JsonProperty("displayName")
    private String displayName;

    /**
     * 头像文字兜底（匿名场景省略）
     */
    @JsonProperty("avatarText")
    private String avatarText;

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
