package com.echofeed.post.vo.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.echofeed.post.vo.tag.TagVO;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 管理端帖子分页列表摘要视图对象。
 */
@Data
public class PostSummaryVO {

    @JsonProperty("anonymousEnabled")
    private boolean anonymousEnabled;

    @JsonProperty("anonymous_eligible")
    private boolean anonymousEligible;

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("post_id")
    @JsonStringId
    private Long postId;

    @JsonProperty("title")
    private String title;

    @JsonProperty("cover_image_url")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String coverImageUrl;

    @JsonProperty("cover_thumbnail")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String coverThumbnail;

    @JsonProperty("content_source")
    private int contentSource;

    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    @JsonProperty("source_space_id")
    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long sourceSpaceId;

    @JsonProperty("source_space")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String sourceSpace;

    @JsonProperty("source_author")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String sourceAuthor;

    @JsonProperty("status")
    private int status;

    @JsonProperty("shelf_status")
    private int shelfStatus;

    @JsonProperty("is_pinned")
    private boolean pinned;

    @JsonProperty("pinned_at")
    private Long pinnedAt;

    @JsonProperty("pinned_expire_at")
    private Long pinnedExpireAt;

    @JsonProperty("pin_type")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String pinType;

    @JsonProperty("display_like_count")
    private int displayLikeCount;

    @JsonProperty("post_type")
    private int postType;

    @JsonProperty("template_group_id")
    @JsonStringId
    private Long templateGroupId;

    @JsonProperty("template_item_id")
    @JsonStringId
    private Long templateItemId;

    @JsonProperty("comments_enabled")
    private boolean commentsEnabled;

    @JsonProperty("created_at")
    private long createdAt;

    @JsonProperty("tags")
    private List<TagVO> tags;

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

    @JsonProperty("is_featured")
    private boolean featured;

    @JsonProperty("first_featured_at")
    private Long firstFeaturedAt;

    @JsonProperty("total_points")
    private int totalPoints;
}
