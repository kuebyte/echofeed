package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 实名被回复目标展示 VO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class RealReplyToVO implements CommentReplyToVO {

    @JsonProperty("isSelf")
    private boolean self;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Builder.Default
    private String avatar = "";

    @JsonStringId
    private long commentId;

    @JsonStringId
    private long userId;

    @Builder.Default
    private String displayName = "";
}
