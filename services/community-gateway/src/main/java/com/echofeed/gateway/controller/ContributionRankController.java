package com.echofeed.gateway.controller;

import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.rank.FeaturedPostsResponseDTO;
import com.echofeed.api.post.dto.rank.ScoreRulesResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceDetailResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceRankResponseDTO;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.service.ContributionRankService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 社区月度贡献排行榜只读控制器（4 个全强类型端点，天然不透传网关 scene 参数，原样保留 403 space_detail_forbidden）。
 */
@RestController
@RequestMapping("/api/v1/community/contribution-rank")
@RequiredArgsConstructor
public class ContributionRankController {

    private final ContributionRankService rankService;

    /**
     * 1. 查询月度贡献排行榜总榜与当前空间排名摘要。
     */
    @GetMapping("")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<PostApiResponse<SpaceRankResponseDTO>> getContributionRank(
            @RequestParam(value = "month", required = false) String month
    ) {
        return ResponseEntity.ok(rankService.getContributionRank(month));
    }

    /**
     * 2. 查询指定空间月度贡献明细与创作者榜单分页。
     */
    @GetMapping("/space-detail")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<PostApiResponse<SpaceDetailResponseDTO>> getSpaceDetail(
            @RequestParam(value = "month", required = false) String month,
            @RequestParam(value = "space_id", required = false) String spaceId,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "size", required = false) String size
    ) {
        return ResponseEntity.ok(rankService.getSpaceDetail(month, spaceId, cursor, size));
    }

    /**
     * 3. 查询指定空间当月精选帖子列表。
     */
    @GetMapping("/featured-posts")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<PostApiResponse<FeaturedPostsResponseDTO>> getFeaturedPosts(
            @RequestParam(value = "month", required = false) String month,
            @RequestParam(value = "space_id", required = false) String spaceId,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "size", required = false) String size
    ) {
        return ResponseEntity.ok(rankService.getFeaturedPosts(month, spaceId, cursor, size));
    }

    /**
     * 4. 查询月度贡献积分规则与可选历史月份列表。
     */
    @GetMapping("/rules")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<PostApiResponse<ScoreRulesResponseDTO>> getRules() {
        return ResponseEntity.ok(rankService.getRules());
    }
}
