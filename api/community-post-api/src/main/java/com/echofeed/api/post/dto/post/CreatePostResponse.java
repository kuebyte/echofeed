package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发帖成功响应体（严格对齐 {@code PublicPostController.createOwn} 与 {@code AdminPostController.create} 契约）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreatePostResponse {

    /**
     * 帖子主键记录 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 帖子 ID（与 id 保持一致）
     */
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    /**
     * 帖子业务 ID
     */
    @JsonProperty("biz_post_id")
    @JsonStringId
    private Long bizPostId;

    /**
     * 是否为本次新建（幂等重放时为 false）
     */
    @JsonProperty("created")
    private Boolean created;
}
