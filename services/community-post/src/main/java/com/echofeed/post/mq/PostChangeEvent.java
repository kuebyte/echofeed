package com.echofeed.post.mq;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 帖子生命周期 Kafka 事件载荷（投递至 {@code community.post.events}，严格保持既有 JSON 契约）。
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PostChangeEvent {

    @JsonProperty("event_id")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String eventId;

    @JsonProperty("event_type")
    private String eventType;

    @JsonProperty("post_id")
    private long postId;

    @JsonProperty("timestamp")
    private long timestamp;

    @JsonProperty("status")
    private int status;

    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    @JsonProperty("old_target_audience")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<Integer> oldTargetAudience;

    @JsonProperty("is_pinned")
    private boolean pinned;

    @JsonProperty("pin_expire_at")
    private long pinExpireAt;

    @JsonProperty("real_like_count")
    private int realLikeCount;

    @JsonProperty("published_at")
    private long publishedAt;

    @JsonProperty("task_id")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long taskId;

    @JsonProperty("generation")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer generation;

    @JsonProperty("operator_id")
    private long operatorId;

    @JsonProperty("request_id")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String requestId;
}
