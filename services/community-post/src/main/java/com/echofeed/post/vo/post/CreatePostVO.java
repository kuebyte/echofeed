package com.echofeed.post.vo.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 创建帖子响应视图对象（使用 {@link JsonStringId} 自动字符串化 64-bit ID，消除手工 {@code Long.toString}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreatePostVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    @JsonProperty("biz_post_id")
    @JsonStringId
    private Long bizPostId;

    @JsonProperty("created")
    private boolean created;

    public static CreatePostVO of(long id, long bizPostId, boolean created) {
        return new CreatePostVO(id, id, bizPostId, created);
    }
}
