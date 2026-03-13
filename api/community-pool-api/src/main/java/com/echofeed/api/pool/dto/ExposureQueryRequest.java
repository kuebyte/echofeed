package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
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
 * 用户对帖子列表的累计曝光次数批量查询请求体（对应 {@code POST /internal/v1/community/post/exposure}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ExposureQueryRequest {

    /**
     * 目标用户主键 ID
     */
    @NotNull(message = "user_id 不能为空")
    @Positive(message = "user_id 必须为正整数")
    @JsonProperty("user_id")
    @JsonStringId
    private Long userId;

    /**
     * 待查询帖子 ID 列表
     */
    @NotEmpty(message = "post_ids 不能为空")
    @Size(max = 500, message = "post_ids 单次最多 500 个")
    @JsonProperty("post_ids")
    @JsonStringIdList
    private List<@NotNull(message = "post_id 不能为空") @Positive(message = "post_id 必须为正整数") Long> postIds;
}
