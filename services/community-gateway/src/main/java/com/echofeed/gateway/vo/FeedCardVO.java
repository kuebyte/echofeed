package com.echofeed.gateway.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 对外返回的 Feed 卡片标准视图（严格对齐前端字段契约、布尔键名唯一性与 64 位字符串 ID 格式）。
 */
@Data
public class FeedCardVO {

    @JsonProperty("canDelete")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean canDelete;

    @JsonProperty("canReply")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean canReply;

    @JsonProperty("canPin")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean canPin;

    @JsonProperty("anonymousEnabled")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean anonymousEnabled;

    @JsonProperty("comments_enabled")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean commentsEnabled;

    @JsonProperty("author")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private PostAuthorVO author;

    @JsonProperty("isSelf")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean self;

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
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<Integer> targetAudience;

    @JsonProperty("source_space_id")
    @JsonStringId
    private Long sourceSpaceId = 0L;

    @JsonProperty("source_space_name")
    private String sourceSpaceName = "";

    @JsonProperty("source_name")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String sourceName;

    @JsonProperty("source_author")
    private String sourceAuthor = "";

    @JsonProperty("source_avatar")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String sourceAvatar;

    @JsonProperty("display_like_count")
    private int displayLikeCount;

    @JsonProperty("is_pinned")
    private boolean pinned;

    @JsonProperty("is_featured")
    private boolean featured;

    @JsonProperty("pin_type")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String pinType;

    @JsonProperty("pin_expire_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long pinExpireAt;

    @JsonProperty("is_liked")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean liked;

    @JsonProperty("status")
    private int status;

    @JsonProperty("tags")
    private List<PostTagVO> tags = new ArrayList<>();

    @JsonProperty("images")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<String> images;

    @JsonProperty("video_url")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String videoUrl;

    @JsonProperty("video_duration")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer videoDuration;

    @JsonProperty("created_at")
    private OffsetDateTime createdAt;

    @JsonProperty("published_at_display")
    private String publishedAtDisplay = "";

    /**
     * 置顶到期时间小于等于 0 时归一化为 null，避免对外输出无效时间戳。
     */
    public Long getPinExpireAt() {
        return (pinExpireAt != null && pinExpireAt > 0L) ? pinExpireAt : null;
    }

    public void setPinExpireAt(Long pinExpireAt) {
        this.pinExpireAt = (pinExpireAt != null && pinExpireAt > 0L) ? pinExpireAt : null;
    }

    /**
     * 标签列表保持非 null 语义，确保前端始终收到数组结构。
     */
    public List<PostTagVO> getTags() {
        return tags != null ? tags : List.of();
    }

    public void setTags(List<PostTagVO> tags) {
        this.tags = tags != null ? tags : new ArrayList<>();
    }

    /**
     * 视频时长小于等于 0 时归一化为 null，非视频帖不输出该字段。
     */
    public Integer getVideoDuration() {
        return (videoDuration != null && videoDuration > 0) ? videoDuration : null;
    }

    public void setVideoDuration(Integer videoDuration) {
        this.videoDuration = (videoDuration != null && videoDuration > 0) ? videoDuration : null;
    }
}
