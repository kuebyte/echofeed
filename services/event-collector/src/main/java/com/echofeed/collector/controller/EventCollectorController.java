package com.echofeed.collector.controller;

import com.echofeed.collector.dto.BatchEventReportDTO;
import com.echofeed.collector.dto.SingleEventReportDTO;
import com.echofeed.collector.service.EventIngestionService;
import com.echofeed.collector.vo.CollectorResponse;
import com.echofeed.collector.vo.EmptyPayloadVO;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对外埋点事件上报 HTTP 控制器：
 * <ul>
 *     <li>{@code POST /api/v1/events/report}：单条埋点上报（兼容 {@code application/json} 与 {@code navigator.sendBeacon} 的 {@code text/plain}）；</li>
 *     <li>{@code POST /api/v1/events/batch}：批量埋点上报（兼容裸数组、{@code {"events":[...]}}、{@code {"data":[...]}} 与 {@code null}）；</li>
 *     <li>{@code POST /api/v1/events/duration/batch}：批量页面停留时长上报（统一投递至 {@code track.page.duration}）。</li>
 * </ul>
 */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/events")
@Tag(name = "埋点事件上报接口", description = "对外单条、批量与页面停留时长埋点采集入口")
public class EventCollectorController {

    private final EventIngestionService eventIngestionService;

    /**
     * 处理单条埋点事件上报（{@code POST /api/v1/events/report}）。
     */
    @Operation(summary = "单条埋点上报")
    @PostMapping("/report")
    public ResponseEntity<CollectorResponse<EmptyPayloadVO>> reportSingle(
            @CurrentUser(required = false) UserContext userContext,
            @RequestBody @Valid SingleEventReportDTO request
    ) {
        eventIngestionService.ingestSingle(request, userContext);
        return ResponseEntity.ok(CollectorResponse.success());
    }

    /**
     * 处理批量埋点事件上报（{@code POST /api/v1/events/batch}）。
     */
    @Operation(summary = "批量埋点上报")
    @PostMapping("/batch")
    public ResponseEntity<CollectorResponse<EmptyPayloadVO>> reportBatch(
            @CurrentUser(required = false) UserContext userContext,
            @RequestBody @Valid BatchEventReportDTO request
    ) {
        eventIngestionService.ingestBatch(request, userContext);
        return ResponseEntity.ok(CollectorResponse.success());
    }

    /**
     * 处理批量页面停留时长上报（{@code POST /api/v1/events/duration/batch}）。
     */
    @Operation(summary = "批量页面停留时长上报")
    @PostMapping("/duration/batch")
    public ResponseEntity<CollectorResponse<EmptyPayloadVO>> reportDurationBatch(
            @CurrentUser(required = false) UserContext userContext,
            @RequestBody @Valid BatchEventReportDTO request
    ) {
        eventIngestionService.ingestDurationBatch(request, userContext);
        return ResponseEntity.ok(CollectorResponse.success());
    }
}
