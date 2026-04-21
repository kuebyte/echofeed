package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 批量标记互动提醒已读请求 DTO（对应 {@code POST /internal/v1/community/interaction-reminders/read}）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class MarkRemindersReadReqDTO extends StrictCommentReqDTO {

    @NotEmpty(message = "reminderIds 不能为空")
    @Size(max = CommentConstants.MAX_READ_REMINDER_IDS, message = "单次最多标记 100 条提醒")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLongList.class)
    private List<Long> reminderIds;
}
