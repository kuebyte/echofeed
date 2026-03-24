package com.echofeed.account.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 退出登录可选请求体（POST /api/v1/auth/logout），支持同时吊销 refresh_token。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LogoutRequest {

    /**
     * 可选待同步吊销的 Refresh Token
     */
    @Size(max = 4096, message = "refresh_token 长度非法")
    @JsonProperty("refresh_token")
    private String refreshToken;
}
