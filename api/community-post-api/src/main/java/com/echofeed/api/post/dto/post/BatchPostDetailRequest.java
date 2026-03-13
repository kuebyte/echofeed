package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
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
 * 批量查询帖子详情与点赞态请求体（对应 {@code POST /api/v1/posts/batch-detail} 与 {@code /api/v1/posts/like-status}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchPostDetailRequest {

    /**
     * 待查询帖子 ID 列表（非空且单次最多 200 个）
     */
    @NotEmpty(message = "post_ids 不能为空")
    @Size(max = 200, message = "post_ids 单次最多 200 个")
    @JsonProperty("post_ids")
    @JsonAlias({"postIds", "ids"})
    @JsonStringIdList
    private List<@NotNull(message = "post_id 不能为空") @Positive(message = "post_id 必须为正整数") Long> postIds;

    /**
     * 可选查看用户 ID（未登录或透传场景下用于聚合点赞态）
     */
    @JsonProperty("user_id")
    @JsonAlias({"userId"})
    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long userId;

    /**
     * 可选社区类型标识（1=discover，2=featured）
     */
    @JsonProperty("community_type")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer communityType;
}
