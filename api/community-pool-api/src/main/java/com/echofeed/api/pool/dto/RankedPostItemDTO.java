package com.echofeed.api.pool.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 精排后的单条内容池 Feed 项（所有 64 位 ID 统一字符串序列化）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class RankedPostItemDTO {

    /**
     * 帖子记录 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 帖子业务 ID
     */
    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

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
     * 封面地址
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
     * 封面类型
     */
    @JsonProperty("cover_type")
    private int coverType;

    /**
     * 帖子内容类型
     */
    @JsonProperty("post_type")
    private long postType;

    /**
     * 视频地址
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
     * 作者名称
     */
    @JsonProperty("author_name")
    @Builder.Default
    private String authorName = "";

    /**
     * 空间名称
     */
    @JsonProperty("space_name")
    @Builder.Default
    private String spaceName = "";

    /**
     * 标签 JSON 字符串
     */
    @JsonProperty("tags")
    @Builder.Default
    private String tags = "[]";

    /**
     * 投放频道列表
     */
    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    /**
     * 是否置顶
     */
    @JsonProperty("is_pinned")
    private boolean pinned;

    /**
     * 置顶类型
     */
    @JsonProperty("pin_type")
    private int pinType;

    /**
     * 置顶过期时间（Unix 秒）
     */
    @JsonProperty("pinned_expire_at")
    private long pinExpireAt;

    /**
     * 发布时间（Unix 秒）
     */
    @JsonProperty("publish_time")
    private long publishTime;

    /**
     * 更新时间（Unix 秒）
     */
    @JsonProperty("updated_at")
    private long updatedAt;

    /**
     * 基础点赞数
     */
    @JsonProperty("base_like_count")
    private long baseLikeCount;

    /**
     * 真实点赞数
     */
    @JsonProperty("real_like_count")
    private long realLikeCount;

    /**
     * 有效阅读 UV
     */
    @JsonProperty("valid_view_uv")
    private long validViewCount;

    /**
     * 完读 UV
     */
    @JsonProperty("complete_read_uv")
    private long finishReadCount;

    /**
     * 累计曝光次数
     */
    @JsonProperty("exposure_count")
    private long exposureCount;

    /**
     * 最终排序得分
     */
    @JsonProperty("score")
    private double score;
}
