package com.echofeed.post.converter;

import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.dto.post.AdminCreatePostReqDTO;
import com.echofeed.post.dto.post.AdminUpdatePostReqDTO;
import com.echofeed.post.dto.post.CreateOwnPostReqDTO;
import com.echofeed.post.dto.post.UpdateOwnPostReqDTO;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.enums.ContentSource;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.enums.PostType;
import com.echofeed.post.vo.post.PostDetailVO;
import com.echofeed.post.vo.post.PostSummaryVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

/**
 * 帖子对象 MapStruct 转换器（编译期生成零反射代码）。
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface PostConverter {

    PostConverter INSTANCE = Mappers.getMapper(PostConverter.class);

    /**
     * 将 C 端发帖请求 DTO 转换为内部创建命令载体，显式屏蔽全部管理端运营特权字段。
     */
    @Mapping(target = "sourceAuthorUserId", ignore = true)
    @Mapping(target = "sourceClueId", ignore = true)
    @Mapping(target = "contentSource", ignore = true)
    @Mapping(target = "sourceSpace", ignore = true)
    @Mapping(target = "sourceAuthor", ignore = true)
    @Mapping(target = "baseLikeCount", ignore = true)
    @Mapping(target = "targetAudience", ignore = true)
    AdminCreatePostReqDTO toInternalCreateReq(CreateOwnPostReqDTO source);

    /**
     * 将 C 端编辑请求 DTO 转换为内部更新命令载体，显式屏蔽全部管理端运营特权字段。
     */
    @Mapping(target = "sourceAuthorUserId", ignore = true)
    @Mapping(target = "contentSource", ignore = true)
    @Mapping(target = "sourceSpace", ignore = true)
    @Mapping(target = "sourceAuthor", ignore = true)
    @Mapping(target = "targetAudience", ignore = true)
    @Mapping(target = "baseLikeCount", ignore = true)
    @Mapping(target = "baseLikeCountProvided", ignore = true)
    AdminUpdatePostReqDTO toInternalUpdateReq(UpdateOwnPostReqDTO source);

    /**
     * 将帖子持久化实体映射为基础详情 VO（空字符串与默认枚举值归一化；标签/置顶/统计/作者脱敏由查询服务补充）。
     */
    @Mapping(target = "title", expression = "java(nonNull(entity.getTitle()))")
    @Mapping(target = "coverType", expression = "java(entity.getCoverType() != null ? entity.getCoverType() : com.echofeed.post.constant.PostConstants.COVER_TYPE_IMAGE)")
    @Mapping(target = "coverImageUrl", expression = "java(nonNull(entity.getCoverImageUrl()))")
    @Mapping(target = "coverThumbnail", expression = "java(nonNull(entity.getCoverThumbnail()))")
    @Mapping(target = "coverRatio", expression = "java(entity.getCoverRatio() != null ? entity.getCoverRatio() : com.echofeed.post.constant.PostConstants.COVER_RATIO_4_TO_3)")
    @Mapping(target = "coverTemplateId", expression = "java(nonNull(entity.getCoverTemplateId()))")
    @Mapping(target = "coverBackgroundColor", expression = "java(nonNull(entity.getCoverBackgroundColor()))")
    @Mapping(target = "coverText", expression = "java(nonNull(entity.getCoverText()))")
    @Mapping(target = "summary", expression = "java(nonNull(entity.getSummary()))")
    @Mapping(target = "content", expression = "java(nonNull(entity.getContent()))")
    @Mapping(target = "contentSource", expression = "java(entity.getContentSource() != null ? entity.getContentSource() : com.echofeed.post.enums.ContentSource.CREATOR.getCode())")
    @Mapping(target = "sourceSpace", expression = "java(nonNull(entity.getSourceSpace()))")
    @Mapping(target = "sourceAuthor", expression = "java(nonNull(entity.getSourceAuthor()))")
    @Mapping(target = "baseLikeCount", expression = "java(entity.getBaseLikeCount() != null ? entity.getBaseLikeCount() : 0)")
    @Mapping(target = "realLikeCount", expression = "java(entity.getRealLikeCount() != null ? entity.getRealLikeCount() : 0)")
    @Mapping(target = "displayLikeCount", expression = "java(entity.getDisplayLikeCount() != null ? entity.getDisplayLikeCount() : 0)")
    @Mapping(target = "status", expression = "java(resolveStatus(entity))")
    @Mapping(target = "shelfStatus", expression = "java(com.echofeed.post.enums.PostStatus.toShelfStatus(resolveStatus(entity)))")
    @Mapping(target = "unpublishReason", expression = "java(nonNull(entity.getUnpublishReason()))")
    @Mapping(target = "deleted", expression = "java(Boolean.TRUE.equals(entity.getIsDeleted()))")
    @Mapping(target = "featured", expression = "java(Boolean.TRUE.equals(entity.getIsFeatured()))")
    @Mapping(target = "postType", expression = "java(entity.getPostType() != null ? entity.getPostType().intValue() : com.echofeed.post.enums.PostType.IMAGE.getCode())")
    @Mapping(target = "videoUrl", expression = "java(nonNull(entity.getVideoUrl()))")
    @Mapping(target = "videoVid", expression = "java(nonNull(entity.getVideoVid()))")
    @Mapping(target = "coverUrl", expression = "java(nonNull(entity.getCoverUrl()))")
    @Mapping(target = "commentsEnabled", expression = "java(entity.getCommentsEnabled() == null || entity.getCommentsEnabled())")
    @Mapping(target = "anonymousEnabled", expression = "java(Boolean.TRUE.equals(entity.getAnonymousEnabled()))")
    @Mapping(target = "anonymousEligible", expression = "java(Boolean.TRUE.equals(entity.getAnonymousEligible()))")
    @Mapping(target = "createdAt", expression = "java(entity.getCreatedAt() != null ? entity.getCreatedAt() : 0L)")
    @Mapping(target = "updatedAt", expression = "java(entity.getUpdatedAt() != null ? entity.getUpdatedAt() : 0L)")
    @Mapping(target = "pinned", ignore = true)
    @Mapping(target = "pinnedAt", ignore = true)
    @Mapping(target = "pinnedExpireAt", ignore = true)
    @Mapping(target = "tags", ignore = true)
    @Mapping(target = "media", ignore = true)
    @Mapping(target = "targetAudience", ignore = true)
    PostDetailVO toBaseDetailVO(PostEntity entity);

    /**
     * 将帖子持久化实体映射为基础列表摘要 VO。
     */
    @Mapping(target = "title", expression = "java(nonNull(entity.getTitle()))")
    @Mapping(target = "coverImageUrl", expression = "java(nonNull(entity.getCoverImageUrl()))")
    @Mapping(target = "coverThumbnail", expression = "java(nonNull(entity.getCoverThumbnail()))")
    @Mapping(target = "contentSource", expression = "java(entity.getContentSource() != null ? entity.getContentSource() : com.echofeed.post.enums.ContentSource.CREATOR.getCode())")
    @Mapping(target = "sourceSpace", expression = "java(nonNull(entity.getSourceSpace()))")
    @Mapping(target = "sourceAuthor", expression = "java(nonNull(entity.getSourceAuthor()))")
    @Mapping(target = "status", expression = "java(resolveStatus(entity))")
    @Mapping(target = "shelfStatus", expression = "java(com.echofeed.post.enums.PostStatus.toShelfStatus(resolveStatus(entity)))")
    @Mapping(target = "displayLikeCount", expression = "java(entity.getDisplayLikeCount() != null ? entity.getDisplayLikeCount() : 0)")
    @Mapping(target = "postType", expression = "java(entity.getPostType() != null ? entity.getPostType().intValue() : com.echofeed.post.enums.PostType.IMAGE.getCode())")
    @Mapping(target = "commentsEnabled", expression = "java(entity.getCommentsEnabled() == null || entity.getCommentsEnabled())")
    @Mapping(target = "anonymousEnabled", expression = "java(Boolean.TRUE.equals(entity.getAnonymousEnabled()))")
    @Mapping(target = "anonymousEligible", expression = "java(Boolean.TRUE.equals(entity.getAnonymousEligible()))")
    @Mapping(target = "createdAt", expression = "java(entity.getCreatedAt() != null ? entity.getCreatedAt() : 0L)")
    @Mapping(target = "featured", expression = "java(Boolean.TRUE.equals(entity.getIsFeatured()))")
    @Mapping(target = "firstFeaturedAt", expression = "java(entity.getFirstFeaturedAt() != null ? entity.getFirstFeaturedAt().toEpochSecond() : null)")
    @Mapping(target = "pinned", ignore = true)
    @Mapping(target = "pinnedAt", ignore = true)
    @Mapping(target = "pinnedExpireAt", ignore = true)
    @Mapping(target = "tags", ignore = true)
    @Mapping(target = "targetAudience", ignore = true)
    PostSummaryVO toBaseSummaryVO(PostEntity entity);

    @Named("nonNull")
    default String nonNull(String s) {
        return s != null ? s : "";
    }

    default int resolveStatus(PostEntity entity) {
        return entity != null && entity.getStatus() != null
                ? entity.getStatus()
                : PostStatus.UNPUBLISHED.getCode();
    }
}
