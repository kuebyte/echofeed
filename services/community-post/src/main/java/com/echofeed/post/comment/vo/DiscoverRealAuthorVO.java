package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 主发现流实名评论作者展示 VO（严格对齐标准社区字段白名单）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class DiscoverRealAuthorVO implements CommentAuthorVO {

    @JsonProperty("isSelf")
    private boolean self;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Builder.Default
    private String avatar = "";

    @JsonStringId
    private long userId;

    @Builder.Default
    private String displayName = "";

    @Builder.Default
    private String avatarText = "";

    @JsonStringId
    private long spaceId;

    @Builder.Default
    private String spaceName = "";

    @Builder.Default
    private String avatarUrl = "";
}
