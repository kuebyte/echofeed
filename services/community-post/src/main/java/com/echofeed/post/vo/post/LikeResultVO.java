package com.echofeed.post.vo.post;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

/**
 * 帖子点赞与取消点赞响应视图对象。
 */
@Getter
public class LikeResultVO {

    @JsonProperty("success")
    private final boolean success;

    @JsonProperty("already_liked")
    private final boolean alreadyLiked;

    @JsonProperty("not_liked")
    private final boolean notLiked;

    @JsonProperty("liked")
    private final boolean liked;

    @JsonProperty("is_liked")
    private final boolean isLiked;

    @JsonProperty("display_like_count")
    private final int displayLikeCount;

    @JsonProperty("real_like_count")
    private final int realLikeCount;

    @JsonProperty("status")
    private final int status;

    public LikeResultVO(
            boolean success,
            boolean liked,
            boolean alreadyLiked,
            boolean notLiked,
            int displayLikeCount,
            int realLikeCount,
            int status
    ) {
        this.success = success;
        this.liked = liked;
        this.isLiked = liked;
        this.alreadyLiked = alreadyLiked;
        this.notLiked = notLiked;
        this.displayLikeCount = displayLikeCount;
        this.realLikeCount = realLikeCount;
        this.status = status;
    }
}
