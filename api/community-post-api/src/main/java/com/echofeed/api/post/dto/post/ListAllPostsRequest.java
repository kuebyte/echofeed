package com.echofeed.api.post.dto.post;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 拉取全量已发布帖子 ID 请求体（对应 {@code POST /api/v1/posts/all}，用于内容池降级兜底）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ListAllPostsRequest {

    /**
     * 最多返回的已发布帖子数量
     */
    @Min(value = 1, message = "limit 必须大于等于 1")
    @Max(value = 5000, message = "limit 不能大于 5000")
    @JsonProperty("limit")
    @Builder.Default
    private int limit = 1000;
}
