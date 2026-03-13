package com.echofeed.api.account.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 内部查询单个用户所属空间列表响应体（对应 {@code GET /internal/api/v1/user/spaces}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class UserSpacesResponse {

    /**
     * 目标用户主键 ID
     */
    @JsonProperty("user_id")
    @JsonStringId
    private Long userId;

    /**
     * 用户已加入的空间成员列表
     */
    @JsonProperty("spaces")
    private List<UserSpaceMembershipDTO> spaces;
}
