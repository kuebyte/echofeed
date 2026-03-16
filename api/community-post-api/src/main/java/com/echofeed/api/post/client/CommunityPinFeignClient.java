package com.echofeed.api.post.client;

import com.echofeed.api.post.dto.post.ActivePinsResponse;
import io.github.kuebyte.base.core.response.ApiResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 多场景活跃置顶查询 OpenFeign 契约接口（极速 50ms 快速失败档位，{@code contextId = "communityPinClient"}）。
 */
@FeignClient(name = "community-post", contextId = "communityPinClient")
public interface CommunityPinFeignClient {

    /**
     * 查询指定业务场景下当前生效中的置顶帖子列表。
     *
     * @param scene 场景名称（缺省 {@code discover}，支持 {@code featured}）
     * @return 生效置顶列表响应
     */
    @GetMapping("/internal/v1/community/pins/active")
    ApiResponse<ActivePinsResponse> listActivePins(
            @RequestParam(value = "scene", defaultValue = "discover") String scene
    );
}
