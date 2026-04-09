package com.echofeed.post.vo.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

/**
 * 活跃场景置顶记录视图对象（兼容 {@code community-post-api} 的 {@code post_id/post_record_id} 字段）。
 */
@Getter
public class ActiveScenePinVO {

    @JsonProperty("post_id")
    @JsonStringId
    private final Long postId;

    @JsonProperty("post_record_id")
    @JsonStringId
    private final Long postRecordId;

    @JsonProperty("scene")
    private final String scene;

    @JsonProperty("pin_type")
    private final String pinType;

    @JsonProperty("pinned_at")
    private final long pinnedAt;

    @JsonProperty("expire_at")
    private final long expireAt;

    public ActiveScenePinVO(Long postId, String scene, String pinType, long pinnedAt, long expireAt) {
        this.postId = postId;
        this.postRecordId = postId;
        this.scene = scene;
        this.pinType = pinType;
        this.pinnedAt = pinnedAt;
        this.expireAt = expireAt;
    }
}
