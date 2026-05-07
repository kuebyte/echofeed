package com.echofeed.gateway.controller;

import com.echofeed.gateway.enums.AuthMode;
import com.echofeed.gateway.interceptor.GatewayAccess;
import com.echofeed.gateway.vo.HealthStatusVO;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 网关存活探针控制器（{@code GET /healthz}）。
 */
@RestController
public class HealthController {

    @GetMapping("/healthz")
    @GatewayAccess(auth = AuthMode.NONE, admission = false)
    public ResponseEntity<HealthStatusVO> healthz() {
        return ResponseEntity.ok(HealthStatusVO.ok());
    }
}
