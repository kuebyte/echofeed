package com.echofeed.post.score.controller;

import com.echofeed.post.common.PostResponse;
import com.echofeed.post.interceptor.RequireAdmin;
import com.echofeed.post.score.dto.ContributionMonthReqDTO;
import com.echofeed.post.score.dto.FeatureReqDTO;
import com.echofeed.post.score.dto.RunBatchReqDTO;
import com.echofeed.post.score.dto.ScoreRecordsReqDTO;
import com.echofeed.post.score.enums.ScoreContentType;
import com.echofeed.post.score.service.AdminScoreQueryService;
import com.echofeed.post.score.service.ScoreBatchService;
import com.echofeed.post.score.service.ScoreReconcileService;
import com.echofeed.post.score.vo.BatchRunVO;
import com.echofeed.post.score.vo.FeatureVO;
import com.echofeed.post.score.vo.ScoreRecordsVO;
import com.echofeed.post.score.vo.SpaceMonthlyVO;
import com.echofeed.post.score.vo.SpaceRecordsVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端内容精选、贡献积分明细与月度快照批次控制器（由 {@link RequireAdmin} 统一拦截器校验管理员 JWT）。
 */
@Validated
@RequireAdmin
@RestController
@RequiredArgsConstructor
public class AdminScoreController {

    private final ScoreReconcileService scoreReconcileService;
    private final AdminScoreQueryService adminScoreQueryService;
    private final ScoreBatchService scoreBatchService;

    /**
     * POST /api/admin/v1/posts/feature：将帖子设为积分精选。
     */
    @PostMapping("/api/admin/v1/posts/feature")
    public PostResponse<FeatureVO> featurePost(@RequestBody @Valid FeatureReqDTO req) {
        return PostResponse.ok(scoreReconcileService.setFeatured(ScoreContentType.POST, req.getId(), true));
    }

    /**
     * POST /api/admin/v1/posts/unfeature：取消帖子积分精选（保留首次精选月份与历史分值）。
     */
    @PostMapping("/api/admin/v1/posts/unfeature")
    public PostResponse<FeatureVO> unfeaturePost(@RequestBody @Valid FeatureReqDTO req) {
        return PostResponse.ok(scoreReconcileService.setFeatured(ScoreContentType.POST, req.getId(), false));
    }

    /**
     * POST /api/admin/v1/community/comments/feature：将主发现流评论设为积分精选。
     */
    @PostMapping("/api/admin/v1/community/comments/feature")
    public PostResponse<FeatureVO> featureComment(@RequestBody @Valid FeatureReqDTO req) {
        return PostResponse.ok(scoreReconcileService.setFeatured(ScoreContentType.COMMENT, req.getId(), true));
    }

    /**
     * POST /api/admin/v1/community/comments/unfeature：取消主发现流评论积分精选。
     */
    @PostMapping("/api/admin/v1/community/comments/unfeature")
    public PostResponse<FeatureVO> unfeatureComment(@RequestBody @Valid FeatureReqDTO req) {
        return PostResponse.ok(scoreReconcileService.setFeatured(ScoreContentType.COMMENT, req.getId(), false));
    }

    /**
     * POST /api/admin/v1/community/score/records：单条内容实时积分变动明细查询。
     */
    @PostMapping("/api/admin/v1/community/score/records")
    public PostResponse<ScoreRecordsVO> contentRecords(@RequestBody @Valid ScoreRecordsReqDTO req) {
        return PostResponse.ok(adminScoreQueryService.contentRecords(req));
    }

    /**
     * POST /api/admin/v1/community/contribution/monthly：管理端月度空间贡献排名（含零分空间）。
     */
    @PostMapping("/api/admin/v1/community/contribution/monthly")
    public PostResponse<SpaceMonthlyVO> spaceMonthly(
            @RequestBody(required = false) @Valid ContributionMonthReqDTO req
    ) {
        return PostResponse.ok(adminScoreQueryService.spaceMonthly(req));
    }

    /**
     * POST /api/admin/v1/community/contribution/records：管理端月度贡献积分流水明细。
     */
    @PostMapping("/api/admin/v1/community/contribution/records")
    public PostResponse<SpaceRecordsVO> monthRecords(
            @RequestBody(required = false) @Valid ContributionMonthReqDTO req
    ) {
        return PostResponse.ok(adminScoreQueryService.monthRecords(req));
    }

    /**
     * 手动触发或重跑月度贡献积分快照批次（严格保留主路由及全部 3 个贡献榜运维别名）。
     */
    @PostMapping({
            "/api/admin/v1/community/score/batch/run",
            "/api/admin/v1/community/contribution-rank/batch/run",
            "/api/admin/v1/community/contribution-rank/snapshot/run",
            "/api/admin/v1/community/contribution-rank/publish"
    })
    public PostResponse<BatchRunVO> runBatch(
            @RequestBody(required = false) @Valid RunBatchReqDTO req
    ) {
        String rawCutoffAt = req != null ? req.getCutoffAt() : null;
        return PostResponse.ok(scoreBatchService.runBatch(rawCutoffAt));
    }
}
