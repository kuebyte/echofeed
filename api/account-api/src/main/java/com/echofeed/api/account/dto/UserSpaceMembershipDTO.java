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
 * 用户所属空间及成员角色关系传输对象。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class UserSpaceMembershipDTO {

    /**
     * 空间主键 ID
     */
    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    /**
     * 空间名称
     */
    @JsonProperty("name")
    private String name;

    /**
     * 空间唯一短标识
     */
    @JsonProperty("slug")
    private String slug;

    /**
     * 空间描述
     */
    @JsonProperty("description")
    private String description;

    /**
     * 空间头像地址
     */
    @JsonProperty("avatar_url")
    private String avatarUrl;

    /**
     * 空间可见性（public / private）
     */
    @JsonProperty("visibility")
    private String visibility;

    /**
     * 空间状态
     */
    @JsonProperty("status")
    private Short status;

    /**
     * 用户在该空间内的成员角色（owner / moderator / member）
     */
    @JsonProperty("member_role")
    private String memberRole;

    /**
     * 加入空间时间
     */
    @JsonProperty("joined_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant joinedAt;
}
