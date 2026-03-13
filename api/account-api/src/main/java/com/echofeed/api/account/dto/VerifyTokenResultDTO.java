package com.echofeed.api.account.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 访问令牌实时校验结果传输对象（对应 {@code GET /api/v1/user/verifyToken}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class VerifyTokenResultDTO {

    /**
     * 用户主键 ID
     */
    @JsonProperty("user_id")
    @JsonStringId
    private Long userId;

    /**
     * 用户名
     */
    @JsonProperty("username")
    private String username;

    /**
     * 用户展示昵称
     */
    @JsonProperty("nickname")
    private String nickname;

    /**
     * 头像地址
     */
    @JsonProperty("avatar_url")
    private String avatarUrl;

    /**
     * 用户角色
     */
    @JsonProperty("role")
    private String role;

    /**
     * 用户当前主空间 ID
     */
    @JsonProperty("primary_space_id")
    @JsonStringId
    private Long primarySpaceId;
}
