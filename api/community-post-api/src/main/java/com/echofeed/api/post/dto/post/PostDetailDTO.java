package com.echofeed.api.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 帖子详情传输对象（对齐 {@code /api/v1/posts/detail} 与 {@code /api/v1/posts/batch-detail} 契约）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostDetailDTO {

    /**
     * 原作者用户 ID（匿名帖省略）
     */
    @JsonProperty("source_author_user_id")
    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long sourceAuthorUserId;

    /**
     * 是否开启匿名发布
     */
    @JsonProperty("anonymousEnabled")
    private Boolean anonymousEnabled;

    /**
     * 是否符合匿名展示资格
     */
    @JsonProperty("anonymous_eligible")
    private Boolean anonymousEligible;

    /**
     * 公开作者白名单视图
     */
    @JsonProperty("author")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private PostPublicAuthorDTO author;

    /**
     * 当前访问者是否为发帖本人
     */
    @JsonProperty("isSelf")
    private Boolean self;

    /**
     * 当前访问者是否可删除该帖
     */
    @JsonProperty("canDelete")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean canDelete;

    /**
     * 当前访问者是否可回复该帖
     */
    @JsonProperty("canReply")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean canReply;

    /**
     * 当前访问者是否可置顶该帖
     */
    @JsonProperty("canPin")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean canPin;

    /**
     * 帖子主键记录 ID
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
    private String title;

    /**
     * 封面类型
     */
    @JsonProperty("cover_type")
    private int coverType;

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
    private int coverRatio;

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
     * 文字封面文本内容
     */
    @JsonProperty("cover_text")
    private String coverText;

    /**
     * 帖子摘要
     */
    @JsonProperty("summary")
    private String summary;

    /**
     * 帖子正文内容
     */
    @JsonProperty("content")
    private String content;

    /**
     * 内容来源编码
     */
    @JsonProperty("content_source")
    private int contentSource;

    /**
     * 目标投放频道列表
     */
    @JsonProperty("target_audience")
    private List<Integer> targetAudience;

    /**
     * 来源空间名称（兼容旧字段）
     */
    @JsonProperty("source_space")
    private String sourceSpace;

    /**
     * 来源空间主键 ID
     */
    @JsonProperty("source_space_id")
    @JsonStringId
    private Long sourceSpaceId;

    /**
     * 来源空间规范名称
     */
    @JsonProperty("source_space_name")
    private String sourceSpaceName;

    /**
     * 来源作者名称
     */
    @JsonProperty("source_author")
    private String sourceAuthor;

    /**
     * 来源作者头像（兼容扩展字段）
     */
    @JsonProperty("source_author_avatar")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String sourceAuthorAvatar;

    /**
     * 来源作者展示名称（兼容扩展字段）
     */
    @JsonProperty("source_author_name")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String sourceAuthorName;

    /**
     * 基础点赞数
     */
    @JsonProperty("base_like_count")
    private int baseLikeCount;

    /**
     * 真实点赞数
     */
    @JsonProperty("real_like_count")
    private int realLikeCount;

    /**
     * 前端展示总点赞数
     */
    @JsonProperty("display_like_count")
    private int displayLikeCount;

    /**
     * 冗余阅读 UV（兼容旧字段）
     */
    @JsonProperty("uv")
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private int uv;

    /**
     * 冗余有效阅读 UV（兼容旧字段）
     */
    @JsonProperty("valid_view")
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private int validView;

    /**
     * 冗余完读数（兼容旧字段）
     */
    @JsonProperty("finish_read_count")
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private int finishReadCount;

    /**
     * 帖子发布状态
     */
    @JsonProperty("status")
    private Integer status;

    /**
     * 上下架状态
     */
    @JsonProperty("shelf_status")
    private int shelfStatus;

    /**
     * 下架原因编码
     */
    @JsonProperty("unpublish_reason")
    private String unpublishReason;

    /**
     * 是否已删除
     */
    @JsonProperty("is_deleted")
    private boolean deleted;

    /**
     * 是否置顶
     */
    @JsonProperty("is_pinned")
    private boolean pinned;

    /**
     * 是否已加精
     */
    @JsonProperty("is_featured")
    private boolean featured;

    /**
     * 置顶类型
     */
    @JsonProperty("pin_type")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String pinType;

    /**
     * 置顶时间戳（Unix 秒）
     */
    @JsonProperty("pinned_at")
    private Long pinnedAt;

    /**
     * 置顶过期时间戳（Unix 秒，主契约字段）
     */
    @JsonProperty("pinned_expire_at")
    private Long pinnedExpireAt;

    /**
     * 置顶过期时间戳兼容字段（可选）
     */
    @JsonProperty("pin_expire_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long pinExpireAt;

    /**
     * 关联标签列表
     */
    @JsonProperty("tags")
    private List<TagDTO> tags;

    /**
     * 媒体资源列表
     */
    @JsonProperty("media")
    private List<MediaItemDTO> media;

    /**
     * 帖子类型（1=图文，2=视频）
     */
    @JsonProperty("post_type")
    private int postType;

    /**
     * 视频播放地址
     */
    @JsonProperty("video_url")
    private String videoUrl;

    /**
     * 视频播放时长（秒）
     */
    @JsonProperty("video_duration")
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    private int videoDuration;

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
     * 是否允许评论
     */
    @JsonProperty("comments_enabled")
    private Boolean commentsEnabled;

    /**
     * 帖子统计指标快照
     */
    @JsonProperty("stats")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private PostStatsDTO stats;

    /**
     * 当前查看用户是否已点赞
     */
    @JsonProperty("is_liked")
    private boolean liked;

    /**
     * 创建时间戳（Unix 秒）
     */
    @JsonProperty("created_at")
    private long createdAt;

    /**
     * 更新时间戳（Unix 秒）
     */
    @JsonProperty("updated_at")
    private long updatedAt;

    /**
     * 正式发布时间戳（Unix 秒）
     */
    @JsonProperty("published_at")
    private Long publishedAt;

    /**
     * 定时发布目标时间戳（Unix 秒）
     */
    @JsonProperty("scheduledAt")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long scheduledAt;

    /**
     * 定时发布失败码
     */
    @JsonProperty("scheduleFailureCode")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String scheduleFailureCode;

    /**
     * 定时发布失败原因
     */
    @JsonProperty("scheduleFailureReason")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String scheduleFailureReason;

    /**
     * 定时发布已重试次数
     */
    @JsonProperty("scheduleAttempt")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer scheduleAttempt;
}
