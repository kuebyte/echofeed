package com.echofeed.pool.mq.dto;

import io.github.kuebyte.base.core.json.StringIdDeserializer;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

import java.util.List;

/**
 * Kafka {@code community.post.events} 帖子生命周期变更事件强类型 DTO，与内容发布服务事件载荷语义 100% 一致。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostChangeEvent {

    @JsonProperty("event_id")
    private String eventId;

    @JsonProperty("event_type")
    private String eventType;

    @JsonProperty("post_id")
    @JsonDeserialize(using = StringIdDeserializer.class)
    private Long postId;

    @JsonProperty("timestamp")
    private long timestamp;

    @JsonProperty("status")
    private int status;

    @JsonProperty("publish_time")
    private long publishTime;

    @JsonProperty("published_at")
    private Long publishedAt;

    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    @JsonProperty("old_target_audience")
    private List<Integer> oldTargetAudience;

    @JsonProperty("content_source")
    private int contentSource;

    @JsonProperty("real_like_count")
    private int realLikeCount;

    @JsonProperty("is_pinned")
    @JsonDeserialize(using = FlexibleBooleanDeserializer.class)
    private Boolean isPinned;

    @JsonProperty("pin_expire_at")
    private Long pinExpireAt;

    @JsonProperty("updated_at")
    private Long updatedAt;

    @JsonProperty("task_id")
    @JsonDeserialize(using = StringIdDeserializer.class)
    private Long taskId;

    @JsonProperty("generation")
    private int generation;

    @JsonProperty("operator_id")
    @JsonDeserialize(using = StringIdDeserializer.class)
    private Long operatorId;

    @JsonProperty("request_id")
    private String requestId;

    /**
     * 提取生效发布时间戳（优先 {@code published_at}，缺省回退 {@code publish_time}）。
     */
    public long publishedAtUnix() {
        if (publishedAt != null && publishedAt > 0) {
            return publishedAt;
        }
        return publishTime;
    }

    public long postIdValue() {
        return postId != null ? postId : 0L;
    }

    public boolean isPinnedValue() {
        return Boolean.TRUE.equals(isPinned);
    }
}
