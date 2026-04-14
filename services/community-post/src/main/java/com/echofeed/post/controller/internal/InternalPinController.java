package com.echofeed.post.controller.internal;

import io.github.kuebyte.base.core.response.ApiResponse;
import com.echofeed.post.interceptor.RequireInternalService;
import com.echofeed.post.service.PostPinService;
import com.echofeed.post.vo.post.ActivePinsVO;
import com.echofeed.post.vo.post.ActiveScenePinVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 内部多场景有效置顶查询控制器（供 {@code community-gateway} / {@code community-pool} 经 OpenFeign 调用）。
 */
@RestController
@RequireInternalService
@RequiredArgsConstructor
public class InternalPinController {

    private final PostPinService postPinService;

    @GetMapping("/internal/v1/community/pins/active")
    public ApiResponse<ActivePinsVO> activePins(
            @RequestParam(value = "scene", defaultValue = "discover") String scene
    ) {
        List<ActiveScenePinVO> list = postPinService.listActiveScenePins(scene);
        return ApiResponse.ok(new ActivePinsVO(scene, list));
    }
}
