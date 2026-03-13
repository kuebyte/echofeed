package com.echofeed.api.account.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 内部批量查询多用户所属空间映射响应体（对应 {@code POST /internal/api/v1/user/getSpacesByUserIds}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchUserSpacesResponse {

    /**
     * 按用户 ID（十进制字符串键）分组的空间成员列表
     */
    @JsonProperty("user_spaces")
    private Map<String, List<UserSpaceMembershipDTO>> userSpaces;
}
