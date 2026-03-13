package com.echofeed.api.post.dto.comment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 站内互动提醒未读数响应 DTO（对应 {@code GET /internal/v1/community/interaction-reminders/unread-count}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentUnreadCountDTO {

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 当前未读提醒数量
     */
    @JsonProperty("unreadCount")
    private long unreadCount;
}
