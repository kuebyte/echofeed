package com.echofeed.account.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 加入空间响应视图对象（POST /api/v1/spaces/{id}/join）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SpaceMembershipVO {

    /**
     * 用户主键 ID（64 位字符串化输出）
     */
    @JsonProperty("user_id")
    @JsonStringId
    private Long userId;

    /**
     * 空间主键 ID（64 位字符串化输出）
     */
    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    /**
     * 成员角色（owner / moderator / member）
     */
    @JsonProperty("member_role")
    private String memberRole;

    /**
     * 加入时间（UTC ISO-8601）
     */
    @JsonProperty("joined_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant joinedAt;

    /**
     * 是否幂等重复加入（仅 true 时输出，保持外部契约不变）
     */
    @JsonProperty("already_joined")
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private boolean alreadyJoined;
}
