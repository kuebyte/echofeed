package com.echofeed.post.controller.admin;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.post.common.PostResponse;
import com.echofeed.post.dto.clue.ClueIdReqDTO;
import com.echofeed.post.dto.clue.ListCluesReqDTO;
import com.echofeed.post.dto.clue.UpdateClueStatusReqDTO;
import com.echofeed.post.interceptor.RequireAdmin;
import com.echofeed.post.service.ClueService;
import com.echofeed.post.vo.clue.ClueDetailVO;
import com.echofeed.post.vo.clue.ClueSummaryVO;
import com.echofeed.post.vo.common.PageListVO;
import com.echofeed.post.vo.common.SuccessVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端投稿线索控制器（{@code /api/admin/v1/clues/*}，类级 {@link RequireAdmin} 鉴权）。
 */
@RestController
@RequireAdmin
@RequiredArgsConstructor
public class AdminClueController {

    private final ClueService clueService;

    @PostMapping("/api/admin/v1/clues/list")
    public PostResponse<PageListVO<ClueSummaryVO>> list(
            @RequestBody(required = false) @Valid ListCluesReqDTO req
    ) {
        return PostResponse.ok(clueService.listClues(req));
    }

    @PostMapping("/api/admin/v1/clues/detail")
    public PostResponse<ClueDetailVO> detail(@RequestBody @Valid ClueIdReqDTO req) {
        return PostResponse.ok(clueService.getDetail(req.getId()));
    }

    @PostMapping("/api/admin/v1/clues/status")
    public PostResponse<SuccessVO> updateStatus(
            @CurrentUser UserContext admin,
            @RequestBody @Valid UpdateClueStatusReqDTO req
    ) {
        clueService.updateStatus(
                req.getId(),
                req.getStatus(),
                admin.getUserId(),
                admin.getUsername(),
                req.getNote()
        );
        return PostResponse.ok(SuccessVO.ok());
    }
}
