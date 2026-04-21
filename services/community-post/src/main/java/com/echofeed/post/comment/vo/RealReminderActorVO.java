package com.echofeed.post.comment.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 实名互动提醒行为者 VO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class RealReminderActorVO implements CommentReminderActorVO {

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Builder.Default
    private String avatar = "";

    @Builder.Default
    private String displayName = "";

    @Builder.Default
    private String avatarText = "";
}
