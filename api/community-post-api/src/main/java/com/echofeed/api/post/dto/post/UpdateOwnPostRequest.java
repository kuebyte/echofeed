package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * C 端编辑自有帖子请求体（对应 {@code POST /api/v1/posts/update-own}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class UpdateOwnPostRequest {

    /**
     * 目标帖子主键 ID
     */
    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonProperty("id")
    @JsonAlias({"post_id"})
    @JsonStringId
    private Long id;

    /**
     * 是否开启匿名
     */
    @JsonProperty("anonymousEnabled")
    @JsonAlias({"anonymous_enabled"})
    private Boolean anonymousEnabled;

    /**
     * 帖子标题
     */
    @Size(max = 200, message = "title 长度不能超过 200")
    @JsonProperty("title")
    private String title;

    /**
     * 封面类型
     */
    @JsonProperty("cover_type")
    private Integer coverType;

    /**
     * 封面图片地址
     */
    @JsonProperty("cover_image_url")
    private String coverImageUrl;

    /**
     * 封面缩略图地址
     */
    @JsonProperty("cover_thumbnail")
    private String coverThumbnail;

    /**
     * 封面宽高比编码
     */
    @JsonProperty("cover_ratio")
    private Integer coverRatio;

    /**
     * 封面模板 ID
     */
    @JsonProperty("cover_template_id")
    private String coverTemplateId;

    /**
     * 文字封面背景色
     */
    @JsonProperty("cover_background_color")
    private String coverBackgroundColor;

    /**
     * 文字封面文案
     */
    @JsonProperty("cover_text")
    private String coverText;

    /**
     * 帖子摘要
     */
    @JsonProperty("summary")
    private String summary;

    /**
     * 帖子正文
     */
    @JsonProperty("content")
    private String content;

    /**
     * 来源空间 ID
     */
    @JsonProperty("source_space_id")
    @JsonStringId
    private Long sourceSpaceId;

    /**
     * 关联标签 ID 列表
     */
    @JsonProperty("tag_ids")
    @JsonStringIdList
    private List<Long> tagIds;

    /**
     * 目标投放受众频道列表
     */
    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    /**
     * 是否开启评论
     */
    @JsonProperty("comments_enabled")
    private Boolean commentsEnabled;

    /**
     * 媒体资源列表
     */
    @Valid
    @JsonProperty("media")
    private List<MediaItemDTO> media;

    /**
     * 图片地址列表
     */
    @JsonProperty("image_urls")
    private List<String> imageUrls;

    /**
     * 帖子类型
     */
    @JsonProperty("post_type")
    private Integer postType;

    /**
     * 视频播放地址
     */
    @JsonProperty("video_url")
    private String videoUrl;

    /**
     * 视频云端 VID
     */
    @JsonProperty("video_vid")
    private String videoVid;

    /**
     * 视频封面地址
     */
    @JsonProperty("cover_url")
    private String coverUrl;

    /**
     * 封面模板组 ID
     */
    @JsonProperty("template_group_id")
    @JsonStringId
    private Long templateGroupId;

    /**
     * 封面模板项 ID
     */
    @JsonProperty("template_item_id")
    @JsonStringId
    private Long templateItemId;

    /**
     * 发布模式
     */
    @JsonProperty("publishMode")
    @JsonAlias({"publish_mode"})
    private String publishMode;

    /**
     * 定时发布目标时间戳（Unix 秒）
     */
    @JsonProperty("scheduledAt")
    @JsonAlias({"scheduled_at"})
    private Long scheduledAt;

    /**
     * 兼容透传未显式声明的扩展字段
     */
    @JsonIgnore
    @Builder.Default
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
