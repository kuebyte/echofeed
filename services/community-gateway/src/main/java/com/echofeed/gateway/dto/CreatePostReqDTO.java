package com.echofeed.gateway.dto;

import com.echofeed.api.post.dto.post.MediaItemDTO;
import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * C 端发帖请求体（对应 {@code POST /api/v1/community/posts}，保留未知扩展字段透传与 64 位 ID 兼容）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreatePostReqDTO {

    @JsonProperty("anonymousEnabled")
    @JsonAlias({"anonymous_enabled"})
    private Boolean anonymousEnabled;

    @Size(max = 200, message = "参数错误：title 长度不能超过 200")
    @JsonProperty("title")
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

    @JsonProperty("summary")
    private String summary;

    @JsonProperty("content")
    private String content;

    @JsonProperty("source_space_id")
    @JsonAlias({"space_id", "spaceId"})
    @JsonStringId
    private Long sourceSpaceId;

    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    @JsonProperty("comments_enabled")
    private Boolean commentsEnabled;

    @JsonProperty("tag_ids")
    @JsonStringIdList
    private List<Long> tagIds;

    @Valid
    @JsonProperty("media")
    private List<MediaItemDTO> media;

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

    @JsonProperty("is_draft")
    @JsonAlias({"isDraft"})
    private Boolean draft;

    @JsonProperty("scheduledAt")
    @JsonAlias({"scheduled_at"})
    private Long scheduledAt;

    @JsonIgnore
    private Map<String, Object> extraFields = new LinkedHashMap<>();

    @JsonAnyGetter
    public Map<String, Object> any() {
        return extraFields == null ? Collections.emptyMap() : extraFields;
    }

    @JsonAnySetter
    public void putExtraField(String key, Object value) {
        if (this.extraFields == null) {
            this.extraFields = new LinkedHashMap<>();
        }
        this.extraFields.put(key, value);
    }
}
