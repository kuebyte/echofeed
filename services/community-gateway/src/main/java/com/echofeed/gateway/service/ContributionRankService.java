package com.echofeed.gateway.service;

import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.rank.FeaturedPostsResponseDTO;
import com.echofeed.api.post.dto.rank.ScoreRulesResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceDetailResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceRankResponseDTO;
import com.echofeed.gateway.manager.PostDownstreamManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 社区月度贡献排行榜只读服务：
 * 提供 4 个强类型具名查询方法，天然屏蔽网关内部 {@code scene} 参数并原样保留下游响应与 403 越权契约。
 */
@Service
@RequiredArgsConstructor
public class ContributionRankService {

    private final PostDownstreamManager postManager;

    /**
     * 1. 查询月度贡献排行榜总榜与当前空间排名摘要。
     */
    public PostApiResponse<SpaceRankResponseDTO> getContributionRank(String month) {
        return postManager.getContributionRank(normalizeOptional(month));
    }

    /**
     * 2. 查询指定空间的月度贡献明细与创作者榜单分页。
     */
    public PostApiResponse<SpaceDetailResponseDTO> getSpaceDetail(
            String month,
            String rawSpaceId,
            String cursor,
            String rawSize
    ) {
        return postManager.getSpaceDetail(
                normalizeOptional(month),
                parseSpaceIdOrZero(rawSpaceId),
                normalizeOptional(cursor),
                parseOptionalSize(rawSize)
        );
    }

    /**
     * 3. 查询指定空间当月精选帖子列表。
     */
    public PostApiResponse<FeaturedPostsResponseDTO> getFeaturedPosts(
            String month,
            String rawSpaceId,
            String cursor,
            String rawSize
    ) {
        return postManager.getFeaturedPosts(
                normalizeOptional(month),
                parseSpaceIdOrZero(rawSpaceId),
                normalizeOptional(cursor),
                parseOptionalSize(rawSize)
        );
    }

    /**
     * 4. 查询社区月度贡献积分规则与可选历史月份列表。
     */
    public PostApiResponse<ScoreRulesResponseDTO> getRules() {
        return postManager.getRankRules();
    }

    private static Long parseSpaceIdOrZero(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    /**
     * 兼容非法 size 参数静默回退默认值的契约。
     */
    private static Integer parseOptionalSize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String normalizeOptional(String raw) {
        return (raw != null && !raw.isBlank()) ? raw.trim() : null;
    }
}
