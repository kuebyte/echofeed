package com.echofeed.api.post.dto.comment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 评论列表查询参数（用于 {@code GET /internal/v1/community/comments} 的 {@code @SpringQueryMap} 绑定）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ListCommentsQuery {

    /**
     * 业务场景（discover / featured，缺省 discover）
     */
    private String scene;

    /**
     * 目标帖子主键 ID
     */
    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须为正整数")
    private Long postId;

    /**
     * 分页游标（可选）
     */
    private String cursor;

    /**
     * 排序上下文令牌（可选）
     */
    private String rankingContext;
}
