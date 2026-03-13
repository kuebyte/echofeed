package com.echofeed.api.account.dto;

import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 批量查询用户资料或用户空间成员关系的请求体（兼容字符串与数字 ID 数组）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchUsersRequest {

    /**
     * 待查询用户 ID 列表（非空且单次最多 200 个）
     */
    @NotEmpty(message = "user_ids 不能为空")
    @Size(max = 200, message = "user_ids 单次最多 200 个")
    @JsonProperty("user_ids")
    @JsonStringIdList
    private List<@NotNull(message = "user_id 不能为空") @Positive(message = "user_id 必须为正整数") Long> userIds;
}
