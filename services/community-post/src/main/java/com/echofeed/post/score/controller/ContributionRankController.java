package com.echofeed.post.score.controller;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.post.common.PostResponse;
import com.echofeed.post.interceptor.RequireUser;
import com.echofeed.post.score.service.ContributionRankQueryService;
import com.echofeed.post.score.vo.FeaturedPostsVO;
import com.echofeed.post.score.vo.ScoreRulesVO;
import com.echofeed.post.score.vo.SpaceDetailVO;
import com.echofeed.post.score.vo.SpaceRankVO;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * C 端社区月度贡献积分榜控制器（完整保留 4 个公开/登录态贡献榜接口，全面使用 {@link RequireUser} 与 {@link CurrentUser}）。
 */
@Validated
@RestController
@RequiredArgsConstructor
public class ContributionRankController {

    private final ContributionRankQueryService contributionRankQueryService;

    /**
     * GET /api/v1/community/contribution-rank：查询月度贡献榜 Top 3 空间与当前用户所属空间摘要。
     */
    @RequireUser
    @GetMapping("/api/v1/community/contribution-rank")
    public PostResponse<SpaceRankVO> contributionRank(
            @CurrentUser UserContext user,
            @RequestParam(value = "month", required = false) String month
    ) {
        long spaceId = user.getSpaceId() != null && user.getSpaceId() > 0L ? user.getSpaceId() : 0L;
        return PostResponse.ok(contributionRankQueryService.spaceRank(month, spaceId));
    }

    /**
     * GET /api/v1/community/contribution-rank/space-detail：查询空间贡献创作者明细（仅允许 Top 3 或当前用户所属空间）。
     */
    @RequireUser
    @GetMapping("/api/v1/community/contribution-rank/space-detail")
    public PostResponse<SpaceDetailVO> spaceDetail(
            @CurrentUser UserContext user,
            @RequestParam(value = "month", required = false) String month,
            @RequestParam(value = "space_id", required = false) String spaceId,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "size", required = false) String size
    ) {
        long viewerSpaceId = user.getSpaceId() != null && user.getSpaceId() > 0L ? user.getSpaceId() : 0L;
        return PostResponse.ok(contributionRankQueryService.spaceDetail(month, viewerSpaceId, spaceId, cursor, size));
    }

    /**
     * GET /api/v1/community/contribution-rank/featured-posts：分页返回指定空间月度精选帖子（详情拼装已下沉 Service）。
     */
    @RequireUser
    @GetMapping("/api/v1/community/contribution-rank/featured-posts")
    public PostResponse<FeaturedPostsVO> featuredPosts(
            @CurrentUser UserContext user,
            @RequestParam(value = "month", required = false) String month,
            @RequestParam(value = "space_id", required = false) String spaceId,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "size", required = false) String size
    ) {
        long viewerUserId = user.getUserId() != null && user.getUserId() > 0L ? user.getUserId() : 0L;
        return PostResponse.ok(contributionRankQueryService.featuredPosts(month, spaceId, viewerUserId, cursor, size));
    }

    /**
     * GET /api/v1/community/contribution-rank/rules：公开免鉴权，返回积分规则与可选月份列表。
     */
    @GetMapping("/api/v1/community/contribution-rank/rules")
    public PostResponse<ScoreRulesVO> rules() {
        return PostResponse.ok(contributionRankQueryService.rules());
    }
}
