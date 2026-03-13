package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 指定场景下生效中的单条置顶元数据 DTO（对应 {@code GET /internal/v1/community/pins/active}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ActiveScenePinDTO {

    /**
     * 帖子主键 ID
     */
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    /**
     * 帖子记录 ID（与 post_id 一致，兼容网关既有字段读取）
     */
    @JsonProperty("post_record_id")
    @JsonStringId
    private Long postRecordId;

    /**
     * 置顶归属场景（discover / featured）
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 置顶类型（如 normal / strong）
     */
    @JsonProperty("pin_type")
    private String pinType;

    /**
     * 置顶生效时间戳（Unix 秒）
     */
    @JsonProperty("pinned_at")
    private long pinnedAt;

    /**
     * 置顶过期时间戳（Unix 秒）
     */
    @JsonProperty("expire_at")
    private long expireAt;
}
