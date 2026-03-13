package com.echofeed.api.post.dto.post;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 拉取全量已发布帖子 ID 响应体（对应 {@code POST /api/v1/posts/all}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostIdListResponse {

    /**
     * 已发布帖子 ID 条目列表
     */
    @JsonProperty("list")
    private List<PostIdItemDTO> list;
}
