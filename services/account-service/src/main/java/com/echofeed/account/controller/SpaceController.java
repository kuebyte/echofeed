package com.echofeed.account.controller;

import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.account.dto.CreateSpaceRequest;
import com.echofeed.account.dto.UpdateSpaceRequest;
import com.echofeed.account.interceptor.OptionalAuth;
import com.echofeed.account.interceptor.RequireAuth;
import com.echofeed.account.service.SpaceService;
import com.echofeed.account.vo.SpaceMembershipVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 空间/圈子 CRUD 与成员加入/退出接口控制器。
 */
@Validated
@RestController
@RequiredArgsConstructor
public class SpaceController {

    private final SpaceService spaceService;

    /**
     * 分页查询社区空间列表（GET /api/v1/spaces）。
     */
    @OptionalAuth
    @GetMapping("/api/v1/spaces")
    public ApiResponse<SpacePageResponse> listSpaces(
            @CurrentUser(required = false) UserContext currentUser,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "page_size", defaultValue = "20") int pageSize,
            @RequestParam(value = "visibility", required = false) String visibility,
            @RequestParam(value = "keyword", required = false) String keyword
    ) {
        String callerRole = (currentUser != null && currentUser.getRole() != null) ? currentUser.getRole() : "";
        return ApiResponse.ok(spaceService.listSpaces(callerRole, page, pageSize, visibility, keyword));
    }

    /**
     * 创建新空间并将创建者设为 owner（POST /api/v1/spaces）。
     */
    @RequireAuth
    @PostMapping("/api/v1/spaces")
    public ApiResponse<SpaceInfoDTO> createSpace(
            @CurrentUser UserContext currentUser,
            @RequestBody @Valid CreateSpaceRequest request
    ) {
        return ApiResponse.ok(spaceService.createSpace(currentUser.getUserId(), request));
    }

    /**
     * 获取单个空间详情（GET /api/v1/spaces/{id}，兼容内部服务携带 X-Internal-Token 访问）。
     */
    @OptionalAuth
    @GetMapping("/api/v1/spaces/{id}")
    public ApiResponse<SpaceInfoDTO> getSpace(
            @CurrentUser(required = false) UserContext currentUser,
            @RequestHeader(value = SecurityHeaders.HEADER_INTERNAL_TOKEN, required = false) String internalToken,
            @PathVariable("id") @Positive(message = "无效的空间 ID") Long spaceId
    ) {
        long viewerId = (currentUser != null && currentUser.getUserId() != null) ? currentUser.getUserId() : 0L;
        String viewerRole = (currentUser != null && currentUser.getRole() != null) ? currentUser.getRole() : "";
        return ApiResponse.ok(spaceService.getSpace(spaceId, viewerId, viewerRole, internalToken));
    }

    /**
     * 更新空间信息（PUT /api/v1/spaces/{id}，仅管理员或空间 owner/moderator 可操作）。
     */
    @RequireAuth
    @PutMapping("/api/v1/spaces/{id}")
    public ApiResponse<SpaceInfoDTO> updateSpace(
            @CurrentUser UserContext currentUser,
            @PathVariable("id") @Positive(message = "无效的空间 ID") Long spaceId,
            @RequestBody @Valid UpdateSpaceRequest request
    ) {
        return ApiResponse.ok(spaceService.updateSpace(spaceId, currentUser.getUserId(), currentUser.getRole(), request));
    }

    /**
     * 加入公开启用空间（POST /api/v1/spaces/{id}/join，重复加入幂等）。
     */
    @RequireAuth
    @PostMapping("/api/v1/spaces/{id}/join")
    public ApiResponse<SpaceMembershipVO> joinSpace(
            @CurrentUser UserContext currentUser,
            @PathVariable("id") @Positive(message = "无效的空间 ID") Long spaceId
    ) {
        return ApiResponse.ok(spaceService.joinSpace(currentUser.getUserId(), spaceId, currentUser.getRole()));
    }

    /**
     * 退出指定空间（POST /api/v1/spaces/{id}/leave）。
     */
    @RequireAuth
    @PostMapping("/api/v1/spaces/{id}/leave")
    public ApiResponse<Void> leaveSpace(
            @CurrentUser UserContext currentUser,
            @PathVariable("id") @Positive(message = "无效的空间 ID") Long spaceId
    ) {
        spaceService.leaveSpace(currentUser.getUserId(), spaceId);
        return ApiResponse.ok();
    }
}
