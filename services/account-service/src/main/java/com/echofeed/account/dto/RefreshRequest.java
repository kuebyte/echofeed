package com.echofeed.account.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 令牌刷新请求体（POST /api/v1/auth/refresh）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RefreshRequest {

    /**
     * 当前有效的 Refresh Token
     */
    @NotBlank(message = "refresh_token 不能为空")
    @Size(max = 4096, message = "refresh_token 长度非法")
    @JsonProperty("refresh_token")
    private String refreshToken;
}
