package com.echofeed.gateway.model;

import com.echofeed.gateway.vo.FeedCardVO;

import java.util.List;
import java.util.Map;

/**
 * Feed 推荐管线分页内部聚合结果。
 */
public record FeedPage(
        List<FeedCardVO> list,
        boolean hasMore,
        String sessionId,
        List<ScoredPost> candidates,
        Map<Long, Integer> userPostExposures
) {
}
