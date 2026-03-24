package com.echofeed.account.controller;

import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import com.echofeed.account.dto.LoginRequest;
import com.echofeed.account.dto.LogoutRequest;
import com.echofeed.account.dto.RefreshRequest;
import com.echofeed.account.dto.RegisterRequest;
import com.echofeed.account.service.AuthService;
import com.echofeed.account.vo.AuthVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证、令牌轮换、退出拉黑与实时 Token 校验接口控制器。
 */
@Validated
@RestController
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /**
     * 注册新账号并自动加入默认空间。
     */
    @PostMapping("/api/v1/auth/register")
    public ApiResponse<AuthVO> register(@RequestBody @Valid RegisterRequest request) {
        return ApiResponse.ok(authService.register(request));
    }

    /**
     * 用户名或邮箱登录获取双令牌。
     */
    @PostMapping("/api/v1/auth/login")
    public ApiResponse<AuthVO> login(@RequestBody @Valid LoginRequest request) {
        return ApiResponse.ok(authService.login(request));
    }

    /**
     * 使用 Refresh Token 轮换签发新令牌对。
     */
    @PostMapping("/api/v1/auth/refresh")
    public ApiResponse<AuthVO> refresh(@RequestBody @Valid RefreshRequest request) {
        return ApiResponse.ok(authService.refresh(request.getRefreshToken()));
    }

    /**
     * 退出登录并将 Access Token（及可选 Refresh Token）写入 Redis 黑名单。
     */
    @PostMapping("/api/v1/auth/logout")
    public ApiResponse<Void> logout(
            @RequestHeader(value = SecurityHeaders.HEADER_AUTHORIZATION, required = false) String authHeader,
            @RequestBody(required = false) @Valid LogoutRequest request
    ) {
        String token = requireAuthorizationHeader(authHeader);
        String refreshToken = request != null ? request.getRefreshToken() : null;
        authService.logout(token, refreshToken);
        return ApiResponse.ok();
    }

    /**
     * 实时校验 Access Token 签名、黑名单与最新账号封禁状态。
     */
    @GetMapping("/api/v1/user/verifyToken")
    public ApiResponse<VerifyTokenResultDTO> verifyToken(
            @RequestHeader(value = SecurityHeaders.HEADER_AUTHORIZATION, required = false) String authHeader
    ) {
        return ApiResponse.ok(authService.verifyToken(requireAuthorizationHeader(authHeader)));
    }

    private static String requireAuthorizationHeader(String authHeader) {
        if (authHeader == null || authHeader.isBlank()) {
            throw BusinessException.unauthorized("缺少 Authorization 请求头");
        }
        return authHeader.trim();
    }
}
