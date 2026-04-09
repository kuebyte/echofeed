package com.echofeed.post.vo.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 帖子行为统计视图对象。
 */
@Data
public class PostStatsVO {

    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    @JsonProperty("valid_view_count")
    private long validViewCount;

    @JsonProperty("finish_read_count")
    private long finishReadCount;

    @JsonProperty("real_like_count")
    private long realLikeCount;

    @JsonProperty("exposure_count")
    private long exposureCount;

    @JsonProperty("page_view_count")
    private long pageViewCount;
}
