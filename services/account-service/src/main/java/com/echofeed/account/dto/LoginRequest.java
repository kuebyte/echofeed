package com.echofeed.account.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户登录请求体（POST /api/v1/auth/login），支持 account、username 或 email 三选一。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginRequest {

    /**
     * 通用登录账号（可为用户名或邮箱）
     */
    @Size(max = 128, message = "登录账号长度不能超过 128 个字符")
    @JsonProperty("account")
    private String account;

    /**
     * 用户名（兼容显式字段传参）
     */
    @Size(max = 64, message = "用户名长度不能超过 64 个字符")
    @JsonProperty("username")
    private String username;

    /**
     * 邮箱（兼容显式字段传参）
     */
    @Size(max = 128, message = "邮箱长度不能超过 128 个字符")
    @JsonProperty("email")
    private String email;

    /**
     * 登录明文密码
     */
    @NotBlank(message = "账号和密码不能为空")
    @Size(max = 128, message = "密码长度非法")
    @JsonProperty("password")
    private String password;

    /**
     * 校验 account / username / email 至少提供一项非空白值。
     */
    @JsonIgnore
    @AssertTrue(message = "账号和密码不能为空")
    public boolean isAccountProvided() {
        return hasText(account) || hasText(username) || hasText(email);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
