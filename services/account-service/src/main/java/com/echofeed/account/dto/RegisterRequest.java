package com.echofeed.account.dto;

import com.echofeed.account.constant.AccountConstants;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户注册请求体（POST /api/v1/auth/register）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegisterRequest {

    /**
     * 登录用户名（3-64 位字母、数字、下划线、点或短横线）
     */
    @NotBlank(message = "用户名不能为空")
    @Pattern(
            regexp = AccountConstants.USERNAME_REGEX,
            message = "用户名长度须为 3-64 位，仅支持字母、数字、下划线、点或短横线"
    )
    @JsonProperty("username")
    private String username;

    /**
     * 可选绑定邮箱（最大 128 字符，服务端自动转小写归一化）
     */
    @Email(message = "邮箱格式不正确")
    @Size(max = 128, message = "邮箱长度不能超过 128 个字符")
    @JsonProperty("email")
    private String email;

    /**
     * 登录密码（6-72 字符，BCrypt 限制最多 72 字节）
     */
    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 72, message = "密码长度须在 6 到 72 字节之间")
    @JsonProperty("password")
    private String password;

    /**
     * 可选用户昵称（缺省时默认使用用户名，最大 64 字符）
     */
    @Size(max = 64, message = "昵称长度不能超过 64 个字符")
    @JsonProperty("nickname")
    private String nickname;
}
