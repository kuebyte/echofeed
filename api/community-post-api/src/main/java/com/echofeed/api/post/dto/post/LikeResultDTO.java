package com.echofeed.api.post.dto.post;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子点赞与取消点赞结果 DTO（对应 {@code /api/v1/posts/like} 与 {@code /api/v1/posts/unlike}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class LikeResultDTO {

    /**
     * 操作是否成功
     */
    @JsonProperty("success")
    private boolean success;

    /**
     * 是否原本已点赞（幂等标识）
     */
    @JsonProperty("already_liked")
    private boolean alreadyLiked;

    /**
     * 是否原本未点赞（取消点赞幂等标识）
     */
    @JsonProperty("not_liked")
    private boolean notLiked;

    /**
     * 操作后的点赞状态
     */
    @JsonProperty("liked")
    private boolean liked;

    /**
     * 操作后的点赞状态别名字段
     */
    @JsonProperty("is_liked")
    private boolean isLiked;

    /**
     * 前端展示总点赞数
     */
    @JsonProperty("display_like_count")
    private int displayLikeCount;

    /**
     * 真实点赞数
     */
    @JsonProperty("real_like_count")
    private int realLikeCount;

    /**
     * 帖子当前状态码
     */
    @JsonProperty("status")
    private Integer status;
}
