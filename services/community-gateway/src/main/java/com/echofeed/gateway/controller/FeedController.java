package com.echofeed.gateway.controller;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.service.BrowseDurationService;
import com.echofeed.gateway.service.FeedService;
import com.echofeed.gateway.vo.BrowseDurationVO;
import com.echofeed.gateway.vo.FeedResponseVO;
import com.echofeed.gateway.vo.GatewayResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 多场景 Feed 推荐拉取与浏览时长查询控制器（薄控制器层，零 Servlet API 与越层 Redis 访问）。
 */
@RestController
@RequestMapping("/api/v1/community")
@RequiredArgsConstructor
public class FeedController {

    private final FeedService feedService;
    private final BrowseDurationService browseDurationService;

    /**
     * GET /api/v1/community/feed：支持游客（OptionalAuth）与登录态完整多场景 Feed 推荐。
     */
    @GetMapping("/feed")
    @GatewayAccess(auth = AuthMode.OPTIONAL, admission = true)
    public ResponseEntity<GatewayResponse<FeedResponseVO>> getFeed(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestParam(value = "session_id", required = false) String sessionId,
            @RequestParam(value = "page_index", required = false) String pageIndex,
            @RequestParam(value = "limit", required = false) String limit,
            @RequestParam(value = "page_size", required = false) String pageSize,
            @RequestParam(value = "debug", required = false) String debug,
            @CurrentUser(required = false) UserContext viewer
    ) {
        return GatewayResponses.ok(feedService.getFeed(scene, sessionId, pageIndex, limit, pageSize, debug, viewer));
    }

    /**
     * GET /api/v1/community/browse-duration：查询当日频道累计浏览时长与放行态（需登录）。
     */
    @GetMapping("/browse-duration")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<GatewayResponse<BrowseDurationVO>> getBrowseDuration(
            @RequestParam(value = "scene", required = false) String scene,
            @CurrentUser UserContext user
    ) {
        return GatewayResponses.ok(browseDurationService.getBrowseDuration(scene, user));
    }
}
