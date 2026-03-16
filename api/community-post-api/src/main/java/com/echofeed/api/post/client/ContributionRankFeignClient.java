package com.echofeed.api.post.client;

import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.rank.FeaturedPostsResponseDTO;
import com.echofeed.api.post.dto.rank.ScoreRulesResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceDetailResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceRankResponseDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 社区月度贡献积分榜 OpenFeign 契约接口（榜单 5s 超时档位，{@code contextId = "contributionRankClient"}）。
 */
@FeignClient(name = "community-post", contextId = "contributionRankClient")
public interface ContributionRankFeignClient {

    /**
     * 1. 查询月度贡献榜前三名空间与当前用户所属空间排名摘要。
     *
     * @param month 可选统计月份（格式 {@code YYYY-MM}）
     * @return 月度贡献总榜响应
     */
    @GetMapping("/api/v1/community/contribution-rank")
    PostApiResponse<SpaceRankResponseDTO> getContributionRank(
            @RequestParam(value = "month", required = false) String month
    );

    /**
     * 2. 查询指定空间月度贡献明细与创作者排名分页列表。
     *
     * @param month   可选统计月份（格式 {@code YYYY-MM}）
     * @param spaceId 目标空间主键 ID
     * @param cursor  可选分页游标
     * @param size    可选每页条数
     * @return 空间贡献明细响应
     */
    @GetMapping("/api/v1/community/contribution-rank/space-detail")
    PostApiResponse<SpaceDetailResponseDTO> getSpaceDetail(
            @RequestParam(value = "month", required = false) String month,
            @RequestParam("space_id") Long spaceId,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "size", required = false) Integer size
    );

    /**
     * 3. 分页查询指定空间当月精选帖子及公开详情列表。
     *
     * @param month   可选统计月份（格式 {@code YYYY-MM}）
     * @param spaceId 目标空间主键 ID
     * @param cursor  可选分页游标
     * @param size    可选每页条数
     * @return 空间月度精选帖子列表响应
     */
    @GetMapping("/api/v1/community/contribution-rank/featured-posts")
    PostApiResponse<FeaturedPostsResponseDTO> getFeaturedPosts(
            @RequestParam(value = "month", required = false) String month,
            @RequestParam("space_id") Long spaceId,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "size", required = false) Integer size
    );

    /**
     * 4. 查询社区月度贡献积分规则与可选历史月份列表。
     *
     * @return 积分规则与可选月份列表响应
     */
    @GetMapping("/api/v1/community/contribution-rank/rules")
    PostApiResponse<ScoreRulesResponseDTO> getRules();
}
