package com.echofeed.post.controller;

import io.github.kuebyte.base.core.response.ApiResponse;
import com.echofeed.post.vo.common.HealthStatusVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * 服务存活探针控制器（{@code GET /healthz}，返回标准 {@link ApiResponse}）。
 */
@RestController
public class HealthController {

    @GetMapping("/healthz")
    public ApiResponse<HealthStatusVO> healthz() {
        return ApiResponse.ok(new HealthStatusVO("UP", Instant.now().getEpochSecond()));
    }
}
