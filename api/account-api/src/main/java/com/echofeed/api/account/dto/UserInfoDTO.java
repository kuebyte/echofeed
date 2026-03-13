package com.echofeed.api.account.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 用户资料传输对象（用于用户中心单查与批量查询内部契约）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class UserInfoDTO {

    /**
     * 用户主键 ID（64 位整数字符串化传输）
     */
    @JsonProperty("user_id")
    @JsonStringId
    private Long userId;

    /**
     * 登录用户名
     */
    @JsonProperty("username")
    private String username;

    /**
     * 用户邮箱（脱敏或空值时省略）
     */
    @JsonProperty("email")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String email;

    /**
     * 用户展示昵称
     */
    @JsonProperty("nickname")
    private String nickname;

    /**
     * 用户头像地址
     */
    @JsonProperty("avatar_url")
    private String avatarUrl;

    /**
     * 个人简介
     */
    @JsonProperty("bio")
    private String bio;

    /**
     * 用户角色（如 user / admin）
     */
    @JsonProperty("role")
    private String role;

    /**
     * 账号状态（1=正常，2=禁用）
     */
    @JsonProperty("status")
    private Short status;

    /**
     * 用户主空间 ID
     */
    @JsonProperty("primary_space_id")
    @JsonStringId
    private Long primarySpaceId;

    /**
     * 创建时间（UTC ISO-8601）
     */
    @JsonProperty("created_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant createdAt;

    /**
     * 最近更新时间（UTC ISO-8601）
     */
    @JsonProperty("updated_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant updatedAt;
}
