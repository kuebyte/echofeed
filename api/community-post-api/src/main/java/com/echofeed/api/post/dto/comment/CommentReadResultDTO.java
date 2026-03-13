package com.echofeed.api.post.dto.comment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 批量标记站内互动提醒为已读响应 DTO（对应 {@code POST /internal/v1/community/interaction-reminders/read}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentReadResultDTO {

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 本次实际由未读变更为已读的条数
     */
    @JsonProperty("changedCount")
    private long changedCount;

    /**
     * 变更后剩余未读提醒总数
     */
    @JsonProperty("unreadCount")
    private long unreadCount;
}
