package com.echofeed.post.vo.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

/**
 * 帖子置顶操作响应视图对象。
 */
@Getter
public class PinResultVO {

    @JsonProperty("success")
    private final boolean success;

    @JsonProperty("unpinned_post_id")
    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final Long unpinnedPostId;

    public PinResultVO(boolean success, Long unpinnedPostId) {
        this.success = success;
        this.unpinnedPostId = (unpinnedPostId != null && unpinnedPostId > 0L) ? unpinnedPostId : null;
    }
}
