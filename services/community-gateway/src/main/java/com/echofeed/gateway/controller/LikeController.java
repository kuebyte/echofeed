package com.echofeed.gateway.controller;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.gateway.dto.ToggleLikePathReqDTO;
import com.echofeed.gateway.dto.ToggleLikeReqDTO;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.service.LikeService;
import com.echofeed.gateway.vo.GatewayResponse;
import com.echofeed.gateway.vo.LikeToggleVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 帖子点赞与取消点赞控制器（支持主路由 {@code /posts/like} 与 REST 别名 {@code /posts/{id}/like}）。
 */
@RestController
@RequestMapping("/api/v1/community")
@RequiredArgsConstructor
public class LikeController {

    private final LikeService likeService;

    /**
     * 主契约路由：POST /api/v1/community/posts/like。
     */
    @PostMapping("/posts/like")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<GatewayResponse<LikeToggleVO<?>>> toggle(
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody @Valid ToggleLikeReqDTO request,
            @CurrentUser UserContext user
    ) {
        return GatewayResponses.ok(likeService.toggle(scene, request, user));
    }

    /**
     * 兼容别名路由：POST /api/v1/community/posts/{id}/like（缺省 post_id 注入路径 ID，缺省 action 默认 like）。
     */
    @PostMapping("/posts/{id}/like")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<GatewayResponse<LikeToggleVO<?>>> toggleByPath(
            @PathVariable("id") String rawId,
            @RequestParam(value = "scene", required = false) String scene,
            @RequestBody(required = false) @Valid ToggleLikePathReqDTO body,
            @CurrentUser UserContext user
    ) {
        return GatewayResponses.ok(likeService.toggleByPath(rawId, scene, body, user));
    }
}
