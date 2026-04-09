package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.echofeed.post.common.StrictBooleanDeserializer;
import com.echofeed.post.entity.MediaItem;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

import java.util.List;

/**
 * 管理端更新帖子请求 DTO（通过 {@link #setBaseLikeCount(Integer)} 显式感知 {@code base_like_count} 键是否出现，
 * 无需在 Controller 中解析裸 {@code JsonNode}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class AdminUpdatePostReqDTO {

    @JsonProperty("id")
    @JsonAlias({"post_id"})
    @JsonStringId
    private Long id;

    @JsonProperty("source_author_user_id")
    @JsonStringId
    private Long sourceAuthorUserId;

    @JsonProperty("anonymousEnabled")
    @JsonAlias({"anonymous_enabled"})
    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean anonymousEnabled;

    private String title;

    @JsonProperty("cover_type")
    private Integer coverType;

    @JsonProperty("cover_image_url")
    private String coverImageUrl;

    @JsonProperty("cover_thumbnail")
    private String coverThumbnail;

    @JsonProperty("cover_ratio")
    private Integer coverRatio;

    @JsonProperty("cover_template_id")
    private String coverTemplateId;

    @JsonProperty("cover_background_color")
    private String coverBackgroundColor;

    @JsonProperty("cover_text")
    private String coverText;

    private String summary;

    private String content;

    @JsonProperty("content_source")
    private Integer contentSource;

    @JsonProperty("source_space")
    private String sourceSpace;

    @JsonProperty("source_space_id")
    @JsonStringId
    private Long sourceSpaceId;

    @JsonProperty("source_author")
    private String sourceAuthor;

    @JsonProperty("tag_ids")
    @JsonStringIdList
    private List<Long> tagIds;

    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    @JsonProperty("comments_enabled")
    private Boolean commentsEnabled;

    private List<MediaItem> media;

    @JsonProperty("image_urls")
    private List<String> imageUrls;

    @JsonProperty("base_like_count")
    private Integer baseLikeCount;

    @JsonIgnore
    private boolean baseLikeCountProvided;

    @JsonProperty("post_type")
    private Integer postType;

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

    @JsonProperty("publishMode")
    @JsonAlias({"publish_mode"})
    private String publishMode;

    @JsonProperty("scheduledAt")
    @JsonAlias({"scheduled_at"})
    private Long scheduledAt;

    /**
     * 只要 JSON 中显式出现 {@code base_like_count} 键（即使值为 {@code null}），均标记为已传入以触发不可修改校验。
     */
    @JsonProperty("base_like_count")
    public void setBaseLikeCount(Integer baseLikeCount) {
        this.baseLikeCount = baseLikeCount;
        this.baseLikeCountProvided = true;
    }
}
