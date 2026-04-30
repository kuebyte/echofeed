package com.echofeed.gateway.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 精选频道（featured）专用 Feed 卡片强类型视图（替代原手拼 Map，严格保持字段与 detail_url 契约）。
 */
@Data
public class FeaturedFeedCardVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id = 0L;

    @JsonProperty("post_id")
    @JsonStringId
    private Long postId = 0L;

    @JsonProperty("post_type")
    private int postType;

    @JsonProperty("title")
    private String title = "";

    @JsonProperty("cover_type")
    private int coverType;

    @JsonProperty("cover_image_url")
    private String coverImageUrl;

    @JsonProperty("cover_ratio")
    private int coverRatio;

    @JsonProperty("cover_template_id")
    private String coverTemplateId;

    @JsonProperty("cover_background_color")
    private String coverBackgroundColor;

    @JsonProperty("summary")
    private String summary = "";

    @JsonProperty("content")
    private String content = "";

    @JsonProperty("content_source")
    private int contentSource;

    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    @JsonProperty("source_space_id")
    @JsonStringId
    private Long sourceSpaceId = 0L;

    @JsonProperty("source_space_name")
    private String sourceSpaceName = "";

    @JsonProperty("source_name")
    private String sourceName = "";

    @JsonProperty("source_avatar")
    private String sourceAvatar = "";

    @JsonProperty("display_like_count")
    private int displayLikeCount;

    @JsonProperty("is_liked")
    private boolean liked;

    @JsonProperty("is_pinned")
    private boolean pinned;

    @JsonProperty("is_featured")
    private boolean featured;

    @JsonProperty("comments_enabled")
    private boolean commentsEnabled;

    @JsonProperty("status")
    private int status;

    @JsonProperty("tags")
    private List<PostTagVO> tags = new ArrayList<>();

    @JsonProperty("created_at")
    private OffsetDateTime createdAt;

    @JsonProperty("published_at_display")
    private String publishedAtDisplay = "";

    @JsonProperty("detail_url")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String detailUrl;

    @JsonProperty("images")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<String> images;

    @JsonProperty("video_url")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String videoUrl;

    @JsonProperty("video_duration")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer videoDuration;
}
