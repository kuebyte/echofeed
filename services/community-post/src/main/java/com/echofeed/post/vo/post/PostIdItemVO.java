package com.echofeed.post.vo.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 全量已发布帖子 ID 列表条目视图对象。
 */
@Getter
@AllArgsConstructor
public class PostIdItemVO {

    @JsonProperty("id")
    @JsonStringId
    private final Long id;

    @JsonProperty("created_at")
    private final long createdAt;
}
