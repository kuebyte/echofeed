package com.echofeed.collector.controller;

import com.echofeed.collector.enums.FrequencyDimension;
import com.echofeed.collector.service.FrequencyRankingService;
import com.echofeed.collector.vo.FrequencyRankingVO;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部分钟级频控 Top500 排行榜查询控制器：
 * 受 {@code X-Internal-Token} 拦截器保护，统一对齐标准 {@link ApiResponse}，响应头强制 {@code Cache-Control: no-store}。
 */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/v1/events/frequency")
@Tag(name = "内部频控榜单接口", description = "分钟级用户/设备上报频次 Top500 内部查询")
public class FrequencyRankingController {

    private final FrequencyRankingService rankingService;

    /**
     * 查询指定北京时间自然分钟内上报频次最高的用户（UID）Top500。
     */
    @Operation(summary = "查询用户维度分钟级 Top500 频控榜")
    @GetMapping("/uid/top500")
    public ResponseEntity<ApiResponse<FrequencyRankingVO>> uidTop500(
            @RequestParam(name = "minute", required = false) String minute
    ) {
        FrequencyRankingVO ranking = rankingService.top500(minute, FrequencyDimension.UID);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(ranking));
    }

    /**
     * 查询指定北京时间自然分钟内上报频次最高的设备（Device）Top500。
     */
    @Operation(summary = "查询设备维度分钟级 Top500 频控榜")
    @GetMapping("/device/top500")
    public ResponseEntity<ApiResponse<FrequencyRankingVO>> deviceTop500(
            @RequestParam(name = "minute", required = false) String minute
    ) {
        FrequencyRankingVO ranking = rankingService.top500(minute, FrequencyDimension.DEVICE_ID);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(ranking));
    }
}
