package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.kuebyte.base.mybatis.typehandler.SmallIntArrayTypeHandler;
import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 社区帖子主表实体（映射 {@code posts} 表全部列，零 DDL 变更）。
 */
@Data
@TableName(value = "posts", autoResultMap = true)
public class PostEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("post_id")
    private Long postId;

    private String title;

    @TableField("cover_type")
    private Short coverType;

    @TableField("cover_image_url")
    private String coverImageUrl;

    @TableField("cover_thumbnail")
    private String coverThumbnail;

    @TableField("cover_ratio")
    private Short coverRatio;

    @TableField("cover_template_id")
    private String coverTemplateId;

    @TableField("cover_background_color")
    private String coverBackgroundColor;

    @TableField("cover_text")
    private String coverText;

    private String summary;

    private String content;

    @TableField("content_source")
    private Short contentSource;

    @TableField(value = "target_audience", typeHandler = SmallIntArrayTypeHandler.class)
    private List<Integer> targetAudience;

    @TableField("source_space_id")
    private Long sourceSpaceId;

    @TableField("source_space")
    private String sourceSpace;

    @TableField("source_author")
    private String sourceAuthor;

    @TableField("contributor_user_id")
    private Long contributorUserId;

    @TableField("base_like_count")
    private Integer baseLikeCount;

    @TableField("real_like_count")
    private Integer realLikeCount;

    @TableField("display_like_count")
    private Integer displayLikeCount;

    private Short status;

    @TableField("unpublish_reason")
    private String unpublishReason;

    @TableField("is_deleted")
    private Boolean isDeleted;

    @TableField("is_pinned")
    private Boolean isPinned;

    @TableField("pinned_at")
    private Long pinnedAt;

    @TableField("pinned_expire_at")
    private Long pinnedExpireAt;

    @TableField(value = "media", typeHandler = MediaListJsonbTypeHandler.class)
    private List<MediaItem> media;

    @TableField("post_type")
    private Long postType;

    @TableField("video_url")
    private String videoUrl;

    @TableField("video_vid")
    private String videoVid;

    @TableField("cover_url")
    private String coverUrl;

    @TableField("template_group_id")
    private Long templateGroupId;

    @TableField("template_item_id")
    private Long templateItemId;

    private Integer weight;

    @TableField("comments_enabled")
    private Boolean commentsEnabled;

    @TableField("anonymous_enabled")
    private Boolean anonymousEnabled;

    @TableField("anonymous_eligible")
    private Boolean anonymousEligible;

    @TableField("is_featured")
    private Boolean isFeatured;

    @TableField("first_featured_at")
    private OffsetDateTime firstFeaturedAt;

    @TableField("first_featured_month")
    private LocalDate firstFeaturedMonth;

    @TableField("current_publish_task_id")
    private Long currentPublishTaskId;

    @TableField("created_by")
    private Long createdBy;

    @TableField("updated_by")
    private Long updatedBy;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;

    @TableField("published_at")
    private Long publishedAt;
}
