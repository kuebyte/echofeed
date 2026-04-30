package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 批量帖子详情响应载荷视图（对应 {@code GET /api/v1/community/posts}）。
 */
public record BatchPostsVO(
        @JsonProperty("posts") List<FeedCardVO> posts,
        @JsonProperty("status") @JsonInclude(JsonInclude.Include.NON_NULL) Integer status
) {
    public static BatchPostsVO ofPosts(List<FeedCardVO> posts) {
        return new BatchPostsVO(posts, null);
    }

    public static BatchPostsVO ofOffline(List<FeedCardVO> posts, int offlineStatus) {
        return new BatchPostsVO(posts, offlineStatus);
    }
}
