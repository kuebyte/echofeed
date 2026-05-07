package com.echofeed.gateway.controller;

import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.service.EntryService;
import com.echofeed.gateway.vo.EntryVO;
import com.echofeed.gateway.vo.GatewayResponse;
import com.echofeed.gateway.vo.SuccessVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 社区入口配置聚合与点击态上报控制器。
 */
@RestController
@RequestMapping("/api/v1/community")
@RequiredArgsConstructor
public class EntryController {

    private final EntryService entryService;

    /**
     * GET /api/v1/community/entry：查询社区入口展示与“新内容”红点态（支持游客与登录态）。
     */
    @GetMapping("/entry")
    @GatewayAccess(auth = AuthMode.OPTIONAL, admission = true)
    public ResponseEntity<GatewayResponse<EntryVO>> getEntry(@CurrentUser(required = false) UserContext viewer) {
        return GatewayResponses.ok(entryService.getEntry(viewer));
    }

    /**
     * POST /api/v1/community/entry/click：上报社区入口点击态（需登录）。
     */
    @PostMapping("/entry/click")
    @GatewayAccess(auth = AuthMode.REQUIRED, admission = true)
    public ResponseEntity<GatewayResponse<SuccessVO>> recordClick(@CurrentUser UserContext user) {
        entryService.recordEntryClick(user);
        return GatewayResponses.ok(SuccessVO.ok());
    }
}
