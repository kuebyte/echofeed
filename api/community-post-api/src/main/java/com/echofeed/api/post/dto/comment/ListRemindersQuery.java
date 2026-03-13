package com.echofeed.api.post.dto.comment;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 站内互动提醒列表查询参数（用于 {@code GET /internal/v1/community/interaction-reminders} 的 {@code @SpringQueryMap} 绑定）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ListRemindersQuery {

    /**
     * 业务场景（discover / featured，缺省 discover）
     */
    private String scene;

    /**
     * 分页游标（可选）
     */
    private String cursor;
}
