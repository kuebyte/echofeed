package com.echofeed.post.vo.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.echofeed.post.entity.MediaItem;
import com.echofeed.post.vo.tag.TagVO;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 帖子完整详情视图对象（供 C 端单查/批查与管理端详情共用，严格保留全部既有 JSON 字段名与 64-bit 字符串序列化）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostDetailVO {

    @JsonProperty("source_author_user_id")
    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long sourceAuthorUserId;

    @JsonProperty("anonymousEnabled")
    private boolean anonymousEnabled;

    @JsonProperty("anonymous_eligible")
    private boolean anonymousEligible;

    @JsonProperty("author")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private PostPublicAuthorVO author;

    @JsonProperty("isSelf")
    private boolean self;

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    @JsonProperty("title")
    private String title;

    @JsonProperty("cover_type")
    private int coverType;

    @JsonProperty("cover_image_url")
    private String coverImageUrl;

    @JsonProperty("cover_thumbnail")
    private String coverThumbnail;

    @JsonProperty("cover_ratio")
    private int coverRatio;

    @JsonProperty("cover_template_id")
    private String coverTemplateId;

    @JsonProperty("cover_background_color")
    private String coverBackgroundColor;

    @JsonProperty("cover_text")
    private String coverText;

    @JsonProperty("summary")
    private String summary;

    @JsonProperty("content")
    private String content;

    @JsonProperty("content_source")
    private int contentSource;

    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    @JsonProperty("source_space")
    private String sourceSpace;

    @JsonProperty("source_space_id")
    @JsonStringId
    private Long sourceSpaceId;

    @JsonProperty("source_space_name")
    private String sourceSpaceName;

    @JsonProperty("source_author")
    private String sourceAuthor;

    @JsonProperty("base_like_count")
    private int baseLikeCount;

    @JsonProperty("real_like_count")
    private int realLikeCount;

    @JsonProperty("display_like_count")
    private int displayLikeCount;

    @JsonProperty("status")
    private int status;

    @JsonProperty("shelf_status")
    private int shelfStatus;

    @JsonProperty("unpublish_reason")
    private String unpublishReason;

    @JsonProperty("is_deleted")
    private boolean deleted;

    @JsonProperty("is_pinned")
    private boolean pinned;

    @JsonProperty("is_featured")
    private boolean featured;

    @JsonProperty("pin_type")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String pinType;

    @JsonProperty("pinned_at")
    private Long pinnedAt;

    @JsonProperty("pinned_expire_at")
    private Long pinnedExpireAt;

    @JsonProperty("tags")
    private List<TagVO> tags;

    @JsonProperty("media")
    private List<MediaItem> media;

    @JsonProperty("post_type")
    private int postType;

    @JsonProperty("video_url")
    private String videoUrl;

    @JsonProperty("video_vid")
    private String videoVid;

    @JsonProperty("cover_url")
    private String coverUrl;

    @JsonProperty("template_group_id")
    @JsonStringId
    private Long templateGroupId;

    @JsonProperty("template_item_id")
    @JsonStringId
    private Long templateItemId;

    @JsonProperty("comments_enabled")
    private boolean commentsEnabled;

    @JsonProperty("stats")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private PostStatsVO stats;

    @JsonProperty("is_liked")
    private boolean liked;

    @JsonProperty("created_at")
    private long createdAt;

    @JsonProperty("updated_at")
    private long updatedAt;

    @JsonProperty("published_at")
    private Long publishedAt;

    @JsonProperty("scheduledAt")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long scheduledAt;

    @JsonProperty("scheduleFailureCode")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String scheduleFailureCode;

    @JsonProperty("scheduleFailureReason")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String scheduleFailureReason;

    @JsonProperty("scheduleAttempt")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer scheduleAttempt;
}
