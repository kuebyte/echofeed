package com.echofeed.account.vo;

import com.echofeed.api.account.dto.UserInfoDTO;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 注册、登录与刷新接口的统一返回视图对象。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthVO {

    /**
     * 当前认证用户资料
     */
    @JsonProperty("user")
    private UserInfoDTO user;

    /**
     * 访问令牌（HS256 JWT）
     */
    @JsonProperty("access_token")
    private String accessToken;

    /**
     * 刷新令牌（HS256 JWT）
     */
    @JsonProperty("refresh_token")
    private String refreshToken;

    /**
     * 令牌方案类型（固定为 Bearer）
     */
    @JsonProperty("token_type")
    private String tokenType;

    /**
     * Access Token 有效秒数
     */
    @JsonProperty("expires_in")
    private long expiresIn;
}
