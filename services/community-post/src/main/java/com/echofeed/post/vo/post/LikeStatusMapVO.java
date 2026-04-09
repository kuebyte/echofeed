package com.echofeed.post.vo.post;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 批量点赞状态查询响应视图对象（{@code POST /api/v1/posts/like-status}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LikeStatusMapVO {

    @JsonProperty("liked_map")
    private Map<String, Boolean> likedMap;
}
