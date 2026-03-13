package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 精选流轻量排序正排快照条目（{@code community_type=2}），仅携带排序必需的核心特征字段。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class FeaturedForwardIndexItemDTO {

    /**
     * 帖子主键 ID（兼容字符串与数字入参，序列化强制字符串）
     */
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    /**
     * 发布时间戳（Unix 秒）
     */
    @JsonProperty("published_at")
    private long publishedAt;

    /**
     * 点赞数
     */
    @JsonProperty("like_count")
    private long likeCount;

    /**
     * 帖子上下架状态（1=在线，其余为下架/离线）
     */
    @JsonProperty("post_status")
    @Builder.Default
    private int postStatus = 1;

    /**
     * 最近更新时间戳（Unix 秒）
     */
    @JsonProperty("updated_at")
    private long updatedAt;
}
