package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 按帖子 ID 执行操作或查询的通用请求体（用于删帖 {@code delete-own}、取消点赞 {@code unlike} 等）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PostActionRequest {

    /**
     * 目标帖子主键 ID
     */
    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonProperty("id")
    @JsonAlias({"post_id", "postId"})
    @JsonStringId
    private Long id;

    /**
     * 可选操作用户 ID（网关兼容透传场景）
     */
    @JsonProperty("user_id")
    @JsonAlias({"userId"})
    @JsonStringId
    private Long userId;
}
