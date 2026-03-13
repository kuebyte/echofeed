package com.echofeed.api.post.dto.comment;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 站内互动提醒分页响应 DTO（对应 {@code GET /internal/v1/community/interaction-reminders}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommentReminderPageDTO {

    /**
     * 当前未读提醒总数
     */
    @JsonProperty("unreadCount")
    private long unreadCount;

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    @Builder.Default
    private String scene = "";

    /**
     * 当前页提醒条目列表
     */
    @JsonProperty("items")
    @Builder.Default
    private List<CommentReminderItemDTO> items = new ArrayList<>();

    /**
     * 是否还有更多提醒
     */
    @JsonProperty("hasMore")
    private boolean hasMore;

    /**
     * 下一页游标
     */
    @JsonProperty("nextCursor")
    private String nextCursor;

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
