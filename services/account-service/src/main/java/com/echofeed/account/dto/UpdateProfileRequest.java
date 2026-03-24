package com.echofeed.account.dto;

import com.echofeed.account.constant.AccountConstants;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前用户资料部分更新请求体（PUT /api/v1/users/me）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateProfileRequest {

    /**
     * 可选更新昵称（传入时不可为空白，最大 64 字符）
     */
    @Pattern(regexp = AccountConstants.NON_BLANK_TEXT_REGEX, message = "昵称不能为空且长度不能超过 64 个字符")
    @Size(max = 64, message = "昵称不能为空且长度不能超过 64 个字符")
    @JsonProperty("nickname")
    private String nickname;

    /**
     * 可选更新头像 URL（允许空串清空，最大 512 字符）
     */
    @Size(max = 512, message = "头像 URL 长度不能超过 512 个字符")
    @JsonProperty("avatar_url")
    private String avatarUrl;

    /**
     * 可选更新个人简介（允许空串清空，最大 256 字符）
     */
    @Size(max = 256, message = "个人简介长度不能超过 256 个字符")
    @JsonProperty("bio")
    private String bio;
}
