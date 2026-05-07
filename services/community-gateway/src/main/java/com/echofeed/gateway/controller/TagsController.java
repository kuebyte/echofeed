package com.echofeed.gateway.controller;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.service.TagsService;
import com.echofeed.gateway.vo.GatewayResponse;
import com.echofeed.gateway.vo.TagNamesVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 社区顶层标签名称列表控制器。
 */
@RestController
@RequestMapping("/api/v1/community")
@RequiredArgsConstructor
public class TagsController {

    private final TagsService tagsService;

    /**
     * GET /api/v1/community/tags/names?target_audience=1（支持游客与登录态）。
     */
    @GetMapping("/tags/names")
    @GatewayAccess(auth = AuthMode.OPTIONAL, admission = true)
    public ResponseEntity<GatewayResponse<TagNamesVO>> getTagNames(
            @RequestParam(value = "target_audience", required = false) String targetAudience,
            @CurrentUser(required = false) UserContext viewer
    ) {
        return GatewayResponses.ok(tagsService.getTagNames(targetAudience, viewer));
    }
}
