package com.echofeed.gateway.dto;

import io.github.kuebyte.base.core.json.StringIdListSerializer;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 批量标记互动提醒已读网关请求体（对应 {@code POST /api/v1/community/interaction-reminders/read}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class MarkRemindersReadReqDTO {

    @NotEmpty(message = "reminderIds 不能为空")
    @Size(max = 100, message = "reminderIds 单次最多 100 个")
    @JsonProperty("reminderIds")
    @JsonSerialize(using = StringIdListSerializer.class)
    @JsonDeserialize(using = StrictCanonicalIdListDeserializer.class)
    private List<@NotNull(message = "reminderId 不能为空") @Positive(message = "reminderId 必须为正整数") Long> reminderIds;
}
