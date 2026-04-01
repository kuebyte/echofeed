package com.echofeed.pool.controller;

import com.echofeed.api.pool.dto.RecoveryRunRequestDTO;
import com.echofeed.api.pool.dto.RecoveryStatusResponseDTO;
import com.echofeed.api.pool.dto.RecoveryTriggerResponse;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.service.RecoveryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * PG -> Redis 数据恢复任务控制接口（严格对齐 {@code CommunityPoolFeignClient}）。
 * <p>
 * 仅在 {@code all} 或 {@code api} Profile 下装配，统一使用 {@link ApiResponse} 与 {@link BusinessException}。
 */
@RestController
@RequestMapping("/internal/v1/community/recovery")
@ConditionalOnPoolRole(PoolRole.API)
@RequiredArgsConstructor
public class PoolRecoveryController {

    private final RecoveryService recoveryService;

    /**
     * 触发异步数据恢复任务，并发执行中由 {@link RecoveryService} 抛出 409 {@link BusinessException}。
     */
    @PostMapping("/run")
    public ApiResponse<RecoveryTriggerResponse> triggerRecovery(
            @RequestBody @Valid RecoveryRunRequestDTO request
    ) {
        String scene = request.getScene() != null ? request.getScene().trim() : "";
        if (!scene.isEmpty()
                && !RecoveryService.SCENE_DISCOVER.equals(scene)
                && !RecoveryService.SCENE_FEATURED.equals(scene)
                && !RecoveryService.SCENE_BOTH.equals(scene)) {
            throw BusinessException.badRequest("scene must be discover, featured, or both");
        }
        if (request.isForwardOnly() && request.isInvertedOnly()) {
            throw BusinessException.badRequest("forward_only and inverted_only are mutually exclusive");
        }

        recoveryService.runAsync(request);
        return ApiResponse.ok(RecoveryTriggerResponse.builder()
                .message("recovery started")
                .dryRun(request.isDryRun())
                .build());
    }

    /**
     * 查询当前恢复任务运行状态与最近一次执行结果统计。
     */
    @GetMapping("/status")
    public ApiResponse<RecoveryStatusResponseDTO> recoveryStatus() {
        return ApiResponse.ok(recoveryService.status());
    }
}
