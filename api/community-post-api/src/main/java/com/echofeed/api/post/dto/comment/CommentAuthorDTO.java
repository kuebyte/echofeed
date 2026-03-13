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
 * 评论作者展示视图 DTO（完整兼容发现流实名/匿名白名单及精选流省略 {@code isSelf} 的字段契约）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CommentAuthorDTO {

    /**
     * 当前查看者是否为作者本人（精选场景省略为 null）
     */
    @JsonProperty("isSelf")
    private Boolean self;

    /**
     * 作者头像（匿名评论为固定匿名头像标识）
     */
    @JsonProperty("avatar")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String avatar;

    /**
     * 作者用户主键 ID（匿名场景省略）
     */
    @JsonProperty("userId")
    @JsonStringId
    private Long userId;

    /**
     * 作者展示名称（匿名场景为匿名代称）
     */
    @JsonProperty("displayName")
    private String displayName;

    /**
     * 头像文字兜底（匿名场景省略）
     */
    @JsonProperty("avatarText")
    private String avatarText;

    /**
     * 作者所属空间主键 ID（匿名场景省略）
     */
    @JsonProperty("spaceId")
    @JsonStringId
    private Long spaceId;

    /**
     * 作者所属空间名称（匿名场景省略）
     */
    @JsonProperty("spaceName")
    private String spaceName;

    /**
     * 作者头像 URL（匿名场景省略）
     */
    @JsonProperty("avatarUrl")
    private String avatarUrl;

    /**
     * 扩展字段容器（保留下游扩展字段无损透传）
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
