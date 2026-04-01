package com.echofeed.pool.controller;

import io.github.kuebyte.base.core.response.ApiResponse;
import com.echofeed.pool.vo.HealthStatusVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 存活探针控制器（在全部 4 种 Profile 下均暴露，服务本地健康检查与拆跑进程探针，统一返回 {@link ApiResponse}）。
 */
@RestController
public class HealthzController {

    private static final HealthStatusVO HEALTHY = HealthStatusVO.builder()
            .status("ok")
            .service("community-pool")
            .build();

    @GetMapping("/healthz")
    public ApiResponse<HealthStatusVO> healthz() {
        return ApiResponse.ok(HEALTHY);
    }
}
