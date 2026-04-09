package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.echofeed.post.common.StrictBooleanDeserializer;
import com.echofeed.post.entity.MediaItem;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Data;

import java.util.List;

/**
 * C 端用户发帖请求 DTO（物理隔离 {@code isPinned}/{@code isFeatured}/{@code targetAudience}/{@code contentSource}/
 * {@code baseLikeCount}/{@code sourceAuthorUserId}/{@code sourceClueId}/{@code weight} 等运营专属字段，防止越权注入）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateOwnPostReqDTO {

    @JsonProperty("anonymousEnabled")
    @JsonAlias({"anonymous_enabled"})
    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean anonymousEnabled;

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

    private String summary;

    private String content;

    @JsonProperty("source_space_id")
    @JsonAlias({"space_id", "spaceId"})
    @JsonStringId
    private Long sourceSpaceId;

    @JsonProperty("comments_enabled")
    private Boolean commentsEnabled;

    @JsonProperty("tag_ids")
    @JsonStringIdList
    private List<Long> tagIds;

    private List<MediaItem> media;

    @JsonProperty("image_urls")
    private List<String> imageUrls;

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

    @JsonProperty("publishMode")
    @JsonAlias({"publish_mode"})
    private String publishMode;

    @JsonProperty("is_draft")
    @JsonAlias({"isDraft"})
    private boolean draft;

    @JsonProperty("scheduledAt")
    @JsonAlias({"scheduled_at"})
    private long scheduledAt;
}
