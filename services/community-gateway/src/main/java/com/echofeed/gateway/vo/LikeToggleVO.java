package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 帖子点赞/取消点赞响应载荷视图（discover 返回整数 display_like_count，featured 返回格式化字符串）。
 *
 * @param <T> 展示点赞数类型（{@link Integer} 或 {@link String}）
 */
public record LikeToggleVO<T>(
        @JsonProperty("success") boolean success,
        @JsonProperty("is_liked") boolean isLiked,
        @JsonProperty("changed") boolean changed,
        @JsonProperty("display_like_count") T displayLikeCount,
        @JsonProperty("status") int status
) {
}
