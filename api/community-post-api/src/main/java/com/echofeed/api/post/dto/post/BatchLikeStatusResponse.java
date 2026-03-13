package com.echofeed.api.post.dto.post;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 批量查询用户对多个帖子的点赞状态响应体（对应 {@code POST /api/v1/posts/like-status}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchLikeStatusResponse {

    /**
     * 帖子 ID（十进制字符串键）到是否已点赞的映射表
     */
    @JsonProperty("liked_map")
    private Map<String, Boolean> likedMap;
}
