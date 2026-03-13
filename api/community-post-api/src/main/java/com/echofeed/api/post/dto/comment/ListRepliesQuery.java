package com.echofeed.api.post.dto.comment;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 二级回复列表查询参数（用于 {@code GET /internal/v1/community/comments/replies} 的 {@code @SpringQueryMap} 绑定）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ListRepliesQuery {

    /**
     * 业务场景（discover / featured，缺省 discover）
     */
    private String scene;

    /**
     * 目标根评论主键 ID
     */
    @NotNull(message = "commentId 不能为空")
    @Positive(message = "commentId 必须为正整数")
    private Long commentId;

    /**
     * 分页游标（可选）
     */
    private String cursor;

    /**
     * 排序上下文令牌（可选）
     */
    private String rankingContext;

    /**
     * 单页返回条数（可选，1~100）
     */
    @Min(value = 1, message = "pageSize 必须大于等于 1")
    @Max(value = 100, message = "pageSize 不能大于 100")
    private Integer pageSize;
}
