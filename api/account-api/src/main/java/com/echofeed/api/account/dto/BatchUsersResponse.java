package com.echofeed.api.account.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 内部批量查询用户资料响应体（对应 {@code POST /internal/api/v1/user/batchGetByIds}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchUsersResponse {

    /**
     * 命中的用户资料列表
     */
    @JsonProperty("users")
    private List<UserInfoDTO> users;
}
