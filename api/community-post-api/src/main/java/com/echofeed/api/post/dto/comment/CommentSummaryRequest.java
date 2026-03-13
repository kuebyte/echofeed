package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 批量查询帖子评论摘要统计请求体（对应 {@code POST /internal/v1/community/comments/summary}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentSummaryRequest {

    /**
     * 待查询帖子 ID 列表（非空且单次最多 100 个）
     */
    @NotEmpty(message = "postIds 不能为空")
    @Size(max = 100, message = "postIds 单次最多 100 个")
    @JsonProperty("postIds")
    @JsonStringIdList
    private List<@NotNull(message = "postId 不能为空") @Positive(message = "postId 必须为正整数") Long> postIds;
}
