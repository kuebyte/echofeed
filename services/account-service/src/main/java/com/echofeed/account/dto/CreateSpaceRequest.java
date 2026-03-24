package com.echofeed.account.dto;

import com.echofeed.account.constant.AccountConstants;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 创建空间/圈子请求体（POST /api/v1/spaces）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSpaceRequest {

    /**
     * 空间名称（必填，最大 128 字符）
     */
    @NotBlank(message = "空间名称不能为空且长度不能超过 128 个字符")
    @Size(max = 128, message = "空间名称不能为空且长度不能超过 128 个字符")
    @JsonProperty("name")
    private String name;

    /**
     * 空间唯一短标识（严格 2-64 位，大小写不敏感并在服务端归一化为小写）
     */
    @NotBlank(message = "空间 slug 长度须为 2-64 位，仅支持小写字母、数字和短横线且不能以短横线起止")
    @Pattern(
            regexp = AccountConstants.SPACE_SLUG_REGEX,
            flags = Pattern.Flag.CASE_INSENSITIVE,
            message = "空间 slug 长度须为 2-64 位，仅支持小写字母、数字和短横线且不能以短横线起止"
    )
    @JsonProperty("slug")
    private String slug;

    /**
     * 可选空间简介（最大 512 字符）
     */
    @Size(max = 512, message = "空间简介不能超过 512 个字符")
    @JsonProperty("description")
    private String description;

    /**
     * 可选空间图标 URL（最大 512 字符）
     */
    @Size(max = 512, message = "空间图标 URL 不能超过 512 个字符")
    @JsonProperty("avatar_url")
    private String avatarUrl;

    /**
     * 可选空间可见性（缺省或空串默认 public，支持 public / private）
     */
    @Pattern(
            regexp = AccountConstants.OPTIONAL_SPACE_VISIBILITY_REGEX,
            message = "visibility 仅支持 public 或 private"
    )
    @JsonProperty("visibility")
    private String visibility;
}
