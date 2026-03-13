package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 发现流完整正排快照条目（{@code community_type=1}），完整覆盖 Redis 正排 Hash 字段及封面扩展字段。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DiscoverForwardIndexItemDTO {

    /**
     * 帖子主键 ID（兼容字符串与数字入参，序列化强制字符串）
     */
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    /**
     * 最近更新时间戳（Unix 秒）
     */
    @JsonProperty("updated_at")
    private long updatedAt;

    /**
     * 帖子状态（Redis Hash 存量值如 "0"/"1" 或 "online"/"offline"）
     */
    @JsonProperty("status")
    @Builder.Default
    private String status = "";

    /**
     * 发布时间戳（Unix 秒）
     */
    @JsonProperty("publish_time")
    private long publishTime;

    /**
     * 是否置顶标志（"0"/"1"/"true"/"false"）
     */
    @JsonProperty("is_pinned")
    @Builder.Default
    private String isPinned = "0";

    /**
     * 置顶过期时间戳（Unix 秒）
     */
    @JsonProperty("pinned_expire_at")
    private long pinExpireAt;

    /**
     * 真实点赞数
     */
    @JsonProperty("real_like_count")
    private long realLikeCount;

    /**
     * 基础运营点赞数
     */
    @JsonProperty("base_like_count")
    private long baseLikeCount;

    /**
     * 封面地址（基础字段）
     */
    @JsonProperty("cover")
    @Builder.Default
    private String cover = "";

    /**
     * 视频封面地址
     */
    @JsonProperty("cover_url")
    @Builder.Default
    private String coverUrl = "";

    /**
     * 封面图片地址（可选兼容字段）
     */
    @JsonProperty("cover_image_url")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String coverImageUrl;

    /**
     * 封面类型（1=图片，2=文字，3=视频等）
     */
    @JsonProperty("cover_type")
    private int coverType;

    /**
     * 帖子标题
     */
    @JsonProperty("title")
    @Builder.Default
    private String title = "";

    /**
     * 帖子摘要
     */
    @JsonProperty("summary")
    @Builder.Default
    private String summary = "";

    /**
     * 标签列表 JSON 字符串
     */
    @JsonProperty("tags")
    @Builder.Default
    private String tags = "[]";

    /**
     * 作者展示名称
     */
    @JsonProperty("author_name")
    @Builder.Default
    private String authorName = "";

    /**
     * 所属空间名称
     */
    @JsonProperty("space_name")
    @Builder.Default
    private String spaceName = "";

    /**
     * 有效阅读 UV
     */
    @JsonProperty("valid_view_uv")
    private long validViewUv;

    /**
     * 完读 UV
     */
    @JsonProperty("complete_read_uv")
    private long completeReadUv;

    /**
     * 累计曝光次数
     */
    @JsonProperty("exposure_count")
    private long exposureCount;

    /**
     * 帖子内容类型（1=图文，2=视频）
     */
    @JsonProperty("post_type")
    private long postType;

    /**
     * 视频播放地址
     */
    @JsonProperty("video_url")
    @Builder.Default
    private String videoUrl = "";

    /**
     * 视频时长（秒）
     */
    @JsonProperty("video_duration")
    private int videoDuration;

    /**
     * 内容来源标识
     */
    @JsonProperty("content_source")
    private int contentSource;

    /**
     * 目标投放受众频道列表
     */
    @JsonProperty("target_audience")
    private List<Integer> targetAudience;
}
