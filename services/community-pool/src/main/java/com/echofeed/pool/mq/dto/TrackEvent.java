package com.echofeed.pool.mq.dto;

import io.github.kuebyte.base.core.json.StringIdDeserializer;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

/**
 * Kafka {@code community.track.events} 社区行为埋点事件强类型 DTO。
 * <p>
 * 完整兼容顶层字段与历史嵌套字段（{@code distinct_id} / {@code login_id} / {@code properties.uid} /
 * {@code properties.userId} / {@code properties.user_id} / {@code duration} / {@code duration_ms}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TrackEvent {

    @JsonProperty("event")
    private String event;

    @JsonProperty("scene")
    private String scene;

    @JsonProperty("user_id")
    @JsonDeserialize(using = StringIdDeserializer.class)
    private Long userId;

    @JsonProperty("device_id")
    private String deviceId;

    @JsonProperty("timestamp")
    private long timestamp;

    @JsonProperty("distinct_id")
    private String distinctId;

    @JsonProperty("login_id")
    private String loginId;

    @JsonProperty("time")
    private long time;

    @JsonProperty("properties")
    private TrackEventProps properties;

    /**
     * 解析事件所属场景，优先顶层 {@code scene}，缺省回退 {@code properties.scene}。
     */
    public String resolveScene() {
        if (scene != null && !scene.trim().isEmpty()) {
            return scene.trim();
        }
        if (properties != null && properties.getScene() != null) {
            return properties.getScene().trim();
        }
        return "";
    }

    /**
     * 按优先级依次解析真实用户 ID：
     * {@code top.user_id > properties.uid > properties.userId > properties.user_id > top.login_id > top.distinct_id}。
     */
    public long resolveUserId() {
        if (userId != null && userId > 0) {
            return userId;
        }
        if (properties != null) {
            if (properties.getUid() != null && properties.getUid() > 0) {
                return properties.getUid();
            }
            if (properties.getUserIdCamel() != null && properties.getUserIdCamel() > 0) {
                return properties.getUserIdCamel();
            }
            if (properties.getUserIdSnake() != null && properties.getUserIdSnake() > 0) {
                return properties.getUserIdSnake();
            }
        }
        long parsedLogin = parsePositiveLong(loginId);
        if (parsedLogin > 0) {
            return parsedLogin;
        }
        return parsePositiveLong(distinctId);
    }

    /**
     * 提取帖子 ID，缺省返回 0。
     */
    public long resolvePostId() {
        if (properties != null && properties.getPostId() != null) {
            return properties.getPostId();
        }
        return 0L;
    }

    /**
     * 提取停留时长（秒）：优先 {@code duration_sec}，其次 {@code duration}，最后 {@code duration_ms / 1000}。
     */
    public long resolveDurationSeconds() {
        if (properties == null) {
            return 0L;
        }
        if (properties.getDurationSec() != null && properties.getDurationSec() > 0) {
            return properties.getDurationSec();
        }
        if (properties.getDuration() != null && properties.getDuration() > 0) {
            return properties.getDuration();
        }
        if (properties.getDurationMs() != null && properties.getDurationMs() > 0) {
            return properties.getDurationMs() / 1000L;
        }
        return 0L;
    }

    private static long parsePositiveLong(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            long val = Long.parseLong(raw.trim());
            return Math.max(val, 0L);
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    /**
     * 埋点事件 {@code properties} 属性体。
     */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TrackEventProps {

        @JsonProperty("scene")
        private String scene;

        @JsonProperty("post_id")
        @JsonDeserialize(using = StringIdDeserializer.class)
        private Long postId;

        @JsonProperty("session_id")
        private String sessionId;

        @JsonProperty("post_title")
        private String postTitle;

        @JsonProperty("position")
        private int position;

        @JsonProperty("space_id")
        @JsonDeserialize(using = StringIdDeserializer.class)
        private Long spaceId;

        @JsonProperty("tags")
        private String tags;

        @JsonProperty("uid")
        @JsonDeserialize(using = StringIdDeserializer.class)
        private Long uid;

        @JsonProperty("userId")
        @JsonDeserialize(using = StringIdDeserializer.class)
        private Long userIdCamel;

        @JsonProperty("user_id")
        @JsonDeserialize(using = StringIdDeserializer.class)
        private Long userIdSnake;

        @JsonProperty("is_topped")
        @JsonDeserialize(using = FlexibleBooleanDeserializer.class)
        private Boolean isTopped;

        @JsonProperty("action")
        private String action;

        @JsonProperty("duration_sec")
        @JsonDeserialize(using = StringIdDeserializer.class)
        private Long durationSec;

        @JsonProperty("duration")
        @JsonDeserialize(using = StringIdDeserializer.class)
        private Long duration;

        @JsonProperty("duration_ms")
        @JsonDeserialize(using = StringIdDeserializer.class)
        private Long durationMs;
    }
}
