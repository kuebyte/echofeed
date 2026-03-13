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
 * 帖子点赞请求体（对应 {@code POST /api/v1/posts/like}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LikePostRequest {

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
     * 可选内容来源编码
     */
    @JsonProperty("content_source")
    @JsonAlias({"contentSource"})
    private Integer contentSource;

    /**
     * 可选操作用户 ID
     */
    @JsonProperty("user_id")
    @JsonAlias({"userId"})
    @JsonStringId
    private Long userId;
}
