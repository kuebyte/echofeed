package com.echofeed.post.common;

import java.util.List;

/**
 * 公开帖子批量详情只读接口（供贡献积分榜精选帖子分页接口复用，避免跨模块强耦合）。
 */
public interface PublicPostBatchReader {

    /**
     * 批量查询公开已发布帖子详情（保持输入 postIds 顺序并自动过滤非已发布/已删帖）。
     */
    List<?> batchGetPublicPostDetails(List<Long> postIds, long viewerUserId);
}
