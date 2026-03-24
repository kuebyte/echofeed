package com.echofeed.account.dto;

import com.echofeed.account.constant.AccountConstants;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 更新空间/圈子部分属性请求体（PUT /api/v1/spaces/{id}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateSpaceRequest {

    /**
     * 可选更新空间名称（传入时不可为空白，最大 128 字符）
     */
    @Pattern(regexp = AccountConstants.NON_BLANK_TEXT_REGEX, message = "空间名称不能为空且长度不能超过 128 个字符")
    @Size(max = 128, message = "空间名称不能为空且长度不能超过 128 个字符")
    @JsonProperty("name")
    private String name;

    /**
     * 可选更新空间简介（最大 512 字符）
     */
    @Size(max = 512, message = "空间简介不能超过 512 个字符")
    @JsonProperty("description")
    private String description;

    /**
     * 可选更新空间图标 URL（最大 512 字符）
     */
    @Size(max = 512, message = "空间图标 URL 不能超过 512 个字符")
    @JsonProperty("avatar_url")
    private String avatarUrl;

    /**
     * 可选更新可见性（仅支持 public 或 private）
     */
    @Pattern(
            regexp = AccountConstants.SPACE_VISIBILITY_REGEX,
            message = "visibility 仅支持 public 或 private"
    )
    @JsonProperty("visibility")
    private String visibility;

    /**
     * 可选更新启停状态（0=停用，1=正常）
     */
    @Min(value = 0, message = "status 仅支持 0（停用）或 1（正常）")
    @Max(value = 1, message = "status 仅支持 0（停用）或 1（正常）")
    @JsonProperty("status")
    private Short status;
}
