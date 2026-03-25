package com.echofeed.account.controller;

import com.echofeed.api.account.dto.UserInfoDTO;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.web.CurrentUser;
import com.echofeed.account.dto.UpdateProfileRequest;
import com.echofeed.account.interceptor.OptionalAuth;
import com.echofeed.account.interceptor.RequireAuth;
import com.echofeed.account.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对外用户资料查询与个人资料更新接口控制器。
 */
@Validated
@RestController
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /**
     * 获取当前登录用户完整资料（GET /api/v1/users/me）。
     */
    @RequireAuth
    @GetMapping("/api/v1/users/me")
    public ApiResponse<UserInfoDTO> getMe(@CurrentUser UserContext currentUser) {
        return ApiResponse.ok(userService.getUserById(currentUser.getUserId()));
    }

    /**
     * 更新当前登录用户昵称、头像与个人简介并在事务提交后刷新缓存（PUT /api/v1/users/me）。
     */
    @RequireAuth
    @PutMapping("/api/v1/users/me")
    public ApiResponse<UserInfoDTO> updateMe(
            @CurrentUser UserContext currentUser,
            @RequestBody @Valid UpdateProfileRequest request
    ) {
        return ApiResponse.ok(userService.updateMe(currentUser.getUserId(), request));
    }

    /**
     * 按 ID 查询指定用户资料（GET /api/v1/users/{id}；非本人及非管理员访问时自动脱敏邮箱）。
     */
    @OptionalAuth
    @GetMapping("/api/v1/users/{id}")
    public ApiResponse<UserInfoDTO> getUserById(
            @CurrentUser(required = false) UserContext currentUser,
            @PathVariable("id") @Positive(message = "无效的用户 ID") Long userId
    ) {
        Long viewerId = currentUser != null ? currentUser.getUserId() : null;
        String viewerRole = (currentUser != null && currentUser.getRole() != null) ? currentUser.getRole() : "";
        return ApiResponse.ok(userService.getPublicUserById(userId, viewerId, viewerRole));
    }
}
