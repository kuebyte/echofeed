package com.echofeed.account.controller;

import io.github.kuebyte.base.core.response.ApiResponse;
import com.echofeed.account.vo.HealthStatusVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 业务端口存活探针控制器（GET /healthz）。
 */
@RestController
public class HealthController {

    /**
     * 服务存活探针接口，返回 HTTP 200 与标准 {@code {"code":0,"message":"ok","data":{"status":"ok"}}}。
     */
    @GetMapping("/healthz")
    public ApiResponse<HealthStatusVO> healthz() {
        return ApiResponse.ok(HealthStatusVO.OK);
    }
}
