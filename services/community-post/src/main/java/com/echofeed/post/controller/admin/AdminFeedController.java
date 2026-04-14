package com.echofeed.post.controller.admin;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.common.PostResponse;
import com.echofeed.post.dto.feed.RebuildFeedReqDTO;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.interceptor.RequireAdmin;
import com.echofeed.post.service.FeedRebuildService;
import com.echofeed.post.vo.feed.FeedRebuildRespVO;
import com.echofeed.post.vo.feed.FeedRebuildResultVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端 Feed 全量倒排重建控制器（对应 {@code POST /api/admin/v1/feed/rebuild}）。
 */
@RestController
@RequireAdmin
@RequiredArgsConstructor
public class AdminFeedController {

    private final FeedRebuildService feedRebuildService;

    @PostMapping("/api/admin/v1/feed/rebuild")
    public PostResponse<FeedRebuildRespVO> rebuildFeed(@RequestBody @Valid RebuildFeedReqDTO req) {
        String scene = req.getScene() != null ? req.getScene().trim() : "";
        if (scene.isEmpty() || !feedRebuildService.isValidScene(scene)) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "无效的重建场景: " + scene);
        }
        FeedRebuildResultVO result = feedRebuildService.rebuildScene(scene);
        return PostResponse.ok(new FeedRebuildRespVO(
                result.getScene(),
                true,
                result,
                result.getDurationMs() + "ms"
        ));
    }
}
