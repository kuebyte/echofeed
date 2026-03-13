package com.echofeed.api.post.dto.comment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 全部互动提醒标记已读响应 DTO（对应 {@code POST /internal/v1/community/interaction-reminders/read-all}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentReadAllResultDTO {

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 本次标记已读的条数
     */
    @JsonProperty("changedCount")
    private long changedCount;

    /**
     * 全部已读完成时间戳（Unix 秒）
     */
    @JsonProperty("completedAt")
    private long completedAt;
}
