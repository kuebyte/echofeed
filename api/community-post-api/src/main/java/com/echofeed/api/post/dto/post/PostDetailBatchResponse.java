package com.echofeed.api.post.dto.post;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 批量查询帖子详情响应体（对应 {@code POST /api/v1/posts/batch-detail}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostDetailBatchResponse {

    /**
     * 命中的帖子详情列表
     */
    @JsonProperty("list")
    private List<PostDetailDTO> list;
}
