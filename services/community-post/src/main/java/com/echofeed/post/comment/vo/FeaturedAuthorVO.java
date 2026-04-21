package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 精选频道评论作者展示 VO（遵循精选频道差异化契约：省略 {@code isSelf} 字段，64-bit ID 字符串化输出）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class FeaturedAuthorVO implements CommentAuthorVO {

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Builder.Default
    private String avatar = "";

    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long userId;

    @Builder.Default
    private String displayName = "";

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Builder.Default
    private String avatarText = "";

    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long spaceId;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Builder.Default
    private String spaceName = "";

    @Builder.Default
    private String avatarUrl = "";
}
