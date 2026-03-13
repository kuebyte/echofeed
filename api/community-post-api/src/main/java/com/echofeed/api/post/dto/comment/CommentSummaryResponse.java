package com.echofeed.api.post.dto.comment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量帖子评论摘要响应体（对应 {@code POST /internal/v1/community/comments/summary}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentSummaryResponse {

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    @Builder.Default
    private String scene = "";

    /**
     * 各帖子的评论摘要条目列表
     */
    @JsonProperty("items")
    @Builder.Default
    private List<CommentSummaryItemDTO> items = new ArrayList<>();
}
