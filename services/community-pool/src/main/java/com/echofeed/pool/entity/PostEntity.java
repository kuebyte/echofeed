package com.echofeed.pool.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.kuebyte.base.mybatis.typehandler.SmallIntArrayTypeHandler;
import lombok.Data;

import java.util.List;

/**
 * 社区帖子主表实体（对齐 PostgreSQL {@code posts} 表，复用既有结构零 DDL 改动）。
 */
@Data
@TableName(value = "posts", autoResultMap = true)
public class PostEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long postId;
    private String title;
    private Integer coverType;
    private String coverImageUrl;
    private String coverThumbnail;
    private Integer coverRatio;
    private String coverTemplateId;
    private String coverBackgroundColor;
    private String coverText;
    private String summary;
    private String content;
    private Integer contentSource;
    private Long sourceSpaceId;
    private String sourceSpace;
    private String sourceAuthor;
    private Integer baseLikeCount;
    private Integer realLikeCount;
    private Integer displayLikeCount;
    private Integer status;
    private String unpublishReason;
    private Boolean isDeleted;
    private Boolean isPinned;
    private Long pinnedAt;
    private Long pinnedExpireAt;
    private Boolean isFeatured;
    private Boolean anonymousEnabled;

    @TableField(value = "target_audience", typeHandler = SmallIntArrayTypeHandler.class)
    private List<Integer> targetAudience;

    private Integer postType;
    private String coverUrl;
    private String videoUrl;
    private String videoVid;

    @TableField(value = "media", typeHandler = MediaItemListJsonbTypeHandler.class)
    private List<MediaItem> media;

    private Integer weight;
    private Long createdBy;
    private Long updatedBy;

    @TableField(fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;

    private Long publishedAt;

    /**
     * 获取帖子生效发布时间（优先 published_at，缺省回退 created_at）。
     */
    public long effectivePublishTimeUnix() {
        if (publishedAt != null && publishedAt > 0) {
            return publishedAt;
        }
        return createdAt != null ? createdAt : 0L;
    }
}
