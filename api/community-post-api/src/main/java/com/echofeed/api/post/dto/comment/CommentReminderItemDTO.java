package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单条站内互动提醒条目 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommentReminderItemDTO {

    /**
     * 提醒主键 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    @Builder.Default
    private String scene = "";

    /**
     * 提醒类型（如 comment / reply / like / feature）
     */
    @JsonProperty("type")
    @Builder.Default
    private String type = "";

    /**
     * 关联帖子主键 ID
     */
    @JsonProperty("postId")
    @JsonStringId
    private Long postId;

    /**
     * 关联根评论主键 ID
     */
    @JsonProperty("rootCommentId")
    @JsonStringId
    private Long rootCommentId;

    /**
     * 关联父评论主键 ID
     */
    @JsonProperty("parentCommentId")
    @JsonStringId
    private Long parentCommentId;

    /**
     * 关联目标评论主键 ID
     */
    @JsonProperty("targetCommentId")
    @JsonStringId
    private Long targetCommentId;

    /**
     * 触发提醒的行为者视图
     */
    @JsonProperty("actor")
    private CommentReminderActorDTO actor;

    /**
     * 目标评论内容摘要
     */
    @JsonProperty("targetExcerpt")
    @Builder.Default
    private String targetExcerpt = "";

    /**
     * 父评论或原帖内容摘要
     */
    @JsonProperty("parentExcerpt")
    @Builder.Default
    private String parentExcerpt = "";

    /**
     * 创建时间戳（Unix 秒）
     */
    @JsonProperty("createdAt")
    private long createdAt;

    /**
     * 是否已读
     */
    @JsonProperty("isRead")
    private boolean read;

    /**
     * 目标评论当前状态
     */
    @JsonProperty("targetStatus")
    @Builder.Default
    private String targetStatus = "";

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
