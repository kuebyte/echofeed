package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 批量标记站内互动提醒为已读请求体（对应 {@code POST /internal/v1/community/interaction-reminders/read}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class MarkRemindersReadRequest {

    /**
     * 待标记已读的互动提醒 ID 列表（非空且单次最多 100 个）
     */
    @NotEmpty(message = "reminderIds 不能为空")
    @Size(max = 100, message = "reminderIds 单次最多 100 个")
    @JsonProperty("reminderIds")
    @JsonStringIdList
    private List<@NotNull(message = "reminderId 不能为空") @Positive(message = "reminderId 必须为正整数") Long> reminderIds;
}
