package com.echofeed.account.controller;

import com.echofeed.api.account.dto.BatchSpacesRequest;
import com.echofeed.api.account.dto.BatchSpacesResponse;
import com.echofeed.api.account.dto.BatchUserSpacesResponse;
import com.echofeed.api.account.dto.BatchUsersRequest;
import com.echofeed.api.account.dto.BatchUsersResponse;
import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.api.account.dto.UserSpacesResponse;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import com.echofeed.account.interceptor.RequireInternalToken;
import com.echofeed.account.service.SpaceService;
import com.echofeed.account.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内部微服务只读查询接口控制器（统一要求 {@code X-Internal-Token} 常时间比对鉴权）。
 * <p>
 * 主路径严格对齐 {@code feed-api/account-api} 中的 {@code AccountFeignClient}（{@code /internal/api/v1/*}），
 * 并在同一方法上轻薄保留过渡期 {@code /internal/v1/*} 路径别名以兼容尚未切换完成的上下游服务。
 */
@Validated
@RequireInternalToken
@RestController
@RequiredArgsConstructor
public class InternalController {

    private final UserService userService;
    private final SpaceService spaceService;

    /**
     * 按用户 ID 内部单查用户资料（主路径：{@code GET /internal/api/v1/user/getById?uid=}；过渡别名：{@code GET /internal/v1/users/{id}}）。
     */
    @GetMapping({"/internal/api/v1/user/getById", "/internal/v1/users/{id}"})
    public ApiResponse<UserInfoDTO> getUserById(
            @PathVariable(value = "id", required = false) @Positive(message = "参数 uid 无效") Long pathId,
            @RequestParam(value = "uid", required = false) @Positive(message = "参数 uid 无效") Long uid
    ) {
        long resolvedId = resolveRequiredId(pathId, uid, "参数 uid 无效");
        return ApiResponse.ok(userService.getUserById(resolvedId));
    }

    /**
     * 内部批量查询用户资料（主路径：{@code POST /internal/api/v1/user/batchGetByIds}；过渡别名：{@code POST /internal/v1/users/batch}）。
     */
    @PostMapping({"/internal/api/v1/user/batchGetByIds", "/internal/v1/users/batch"})
    public ApiResponse<BatchUsersResponse> batchGetUsers(@RequestBody @Valid BatchUsersRequest request) {
        return ApiResponse.ok(new BatchUsersResponse(userService.batchGetUsersByIds(request.getUserIds())));
    }

    /**
     * 查询单个用户所属空间列表（主路径：{@code GET /internal/api/v1/user/spaces?userId=}；过渡别名：{@code GET /internal/v1/users/{id}/spaces}）。
     */
    @GetMapping({"/internal/api/v1/user/spaces", "/internal/v1/users/{id}/spaces"})
    public ApiResponse<UserSpacesResponse> getUserSpaces(
            @PathVariable(value = "id", required = false) @Positive(message = "参数 userId 无效") Long pathId,
            @RequestParam(value = "userId", required = false) @Positive(message = "参数 userId 无效") Long userId
    ) {
        long resolvedId = resolveRequiredId(pathId, userId, "参数 userId 无效");
        return ApiResponse.ok(new UserSpacesResponse(resolvedId, spaceService.getUserSpaces(resolvedId)));
    }

    /**
     * 批量查询多个用户所属空间映射（主路径：{@code POST /internal/api/v1/user/getSpacesByUserIds}；过渡别名：{@code POST /internal/v1/users/spaces/batch}）。
     */
    @PostMapping({"/internal/api/v1/user/getSpacesByUserIds", "/internal/v1/users/spaces/batch"})
    public ApiResponse<BatchUserSpacesResponse> batchGetUserSpaces(@RequestBody @Valid BatchUsersRequest request) {
        return ApiResponse.ok(toBatchUserSpacesResponse(spaceService.getSpacesByUserIds(request.getUserIds())));
    }

    /**
     * 按空间 ID 内部单查空间详情（主路径：{@code GET /internal/api/v1/space/getById?spaceId=}；过渡别名：{@code GET /internal/v1/spaces/{id}}）。
     */
    @GetMapping({"/internal/api/v1/space/getById", "/internal/v1/spaces/{id}"})
    public ApiResponse<SpaceInfoDTO> getSpaceById(
            @PathVariable(value = "id", required = false) @Positive(message = "无效的空间 ID") Long pathId,
            @RequestParam(value = "spaceId", required = false) @Positive(message = "无效的空间 ID") Long spaceId
    ) {
        long resolvedId = resolveRequiredId(pathId, spaceId, "无效的空间 ID");
        return ApiResponse.ok(spaceService.getSpaceInternal(resolvedId));
    }

    /**
     * 内部批量查询空间详情（主路径：{@code POST /internal/api/v1/space/batchGetByIds}；过渡别名：{@code POST /internal/v1/spaces/batch}）。
     */
    @PostMapping({"/internal/api/v1/space/batchGetByIds", "/internal/v1/spaces/batch"})
    public ApiResponse<BatchSpacesResponse> batchGetSpaces(@RequestBody @Valid BatchSpacesRequest request) {
        return ApiResponse.ok(new BatchSpacesResponse(spaceService.batchGetSpacesByIds(request.getSpaceIds())));
    }

    private static BatchUserSpacesResponse toBatchUserSpacesResponse(
            Map<Long, List<UserSpaceMembershipDTO>> byUserId
    ) {
        Map<String, List<UserSpaceMembershipDTO>> stringKeyed = new LinkedHashMap<>(byUserId.size());
        for (Map.Entry<Long, List<UserSpaceMembershipDTO>> entry : byUserId.entrySet()) {
            stringKeyed.put(Long.toString(entry.getKey()), entry.getValue());
        }
        return new BatchUserSpacesResponse(stringKeyed);
    }

    private static long resolveRequiredId(Long pathId, Long queryId, String errorMessage) {
        Long candidate = pathId != null ? pathId : queryId;
        if (candidate == null || candidate <= 0L) {
            throw BusinessException.badRequest(errorMessage);
        }
        return candidate;
    }
}
