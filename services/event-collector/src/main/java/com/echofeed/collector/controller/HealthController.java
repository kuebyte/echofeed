package com.echofeed.collector.controller;

import com.echofeed.collector.vo.HealthStatusVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 服务存活探针控制器（{@code GET /healthz}，绕过 JWT 与频控拦截器，返回强类型 {@link HealthStatusVO}）。
 */
@RestController
@Tag(name = "服务探针接口", description = "存活探针检查")
public class HealthController {

    @Operation(summary = "服务存活探针")
    @GetMapping("/healthz")
    public ResponseEntity<HealthStatusVO> healthz() {
        return ResponseEntity.ok(HealthStatusVO.OK);
    }
}
