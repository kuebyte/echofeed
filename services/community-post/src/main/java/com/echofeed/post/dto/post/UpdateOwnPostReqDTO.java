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
 * C 端编辑自有帖子请求 DTO（物理隔离运营特权字段，防止普通用户越权修改投放受众、基础点赞数或精选标识）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateOwnPostReqDTO {

    @JsonProperty("id")
    @JsonAlias({"post_id"})
    @JsonStringId
    private Long id;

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

    @JsonProperty("source_space_id")
    @JsonStringId
    private Long sourceSpaceId;

    @JsonProperty("tag_ids")
    @JsonStringIdList
    private List<Long> tagIds;

    @JsonProperty("comments_enabled")
    private Boolean commentsEnabled;

    private List<MediaItem> media;

    @JsonProperty("image_urls")
    private List<String> imageUrls;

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
}
