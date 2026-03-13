package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 已发布帖子 ID 与创建时间精简条目（对应 {@code POST /api/v1/posts/all} 列表元素）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostIdItemDTO {

    /**
     * 帖子主键 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 帖子创建时间戳（Unix 秒）
     */
    @JsonProperty("created_at")
    private long createdAt;
}
