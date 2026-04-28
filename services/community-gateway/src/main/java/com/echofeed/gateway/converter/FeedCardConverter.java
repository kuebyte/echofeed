package com.echofeed.gateway.converter;

import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.FeaturedForwardIndexItemDTO;
import com.echofeed.api.post.dto.post.ActiveScenePinDTO;
import com.echofeed.api.post.dto.post.PostDetailDTO;
import com.echofeed.api.post.dto.post.PostPublicAuthorDTO;
import com.echofeed.api.post.dto.post.TagDTO;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.model.ActiveScenePin;
import com.echofeed.gateway.model.PostProjection;
import com.echofeed.gateway.vo.FeaturedFeedCardVO;
import com.echofeed.gateway.vo.FeedCardVO;
import com.echofeed.gateway.vo.PostAuthorVO;
import com.echofeed.gateway.vo.PostTagVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于 MapStruct 的编译期零反射对象转换器：覆盖正排/详情 DTO -> {@link PostProjection}、
 * {@link PostProjection} 深拷贝与 {@link FeedCardVO} / {@link FeaturedFeedCardVO} 视图装配。
 */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface FeedCardConverter {

    /**
     * 深拷贝帖子投影快照（避免多场景置顶合并阶段修改共享对象）。
     */
    @Mapping(target = "targetAudience", expression = "java(copyList(source.getTargetAudience()))")
    @Mapping(target = "tags", expression = "java(copyList(source.getTags()))")
    @Mapping(target = "images", expression = "java(copyList(source.getImages()))")
    PostProjection copyProjection(PostProjection source);

    /**
     * 下游活跃置顶 DTO 转为网关内部置顶模型（优先使用 postRecordId，缺省回退 postId）。
     */
    @Mapping(target = "postRecordId", expression = "java(resolvePinPostId(dto))")
    ActiveScenePin toActiveScenePin(ActiveScenePinDTO dto);

    /**
     * 下游公开作者白名单 DTO 转为前端视图对象。
     */
    PostAuthorVO toPostAuthorVO(PostPublicAuthorDTO dto);

    /**
     * 下游帖子标签 DTO 转为网关标签视图对象。
     */
    @Mapping(target = "id", expression = "java(dto.getId() != null ? dto.getId() : 0L)")
    @Mapping(target = "name", expression = "java(nonNull(dto.getName()))")
    @Mapping(target = "categoryId", expression = "java(dto.getCategoryId() != null ? dto.getCategoryId() : 0L)")
    PostTagVO toPostTagVO(TagDTO dto);

    /**
     * 精选流轻量正排 DTO 转为网关投影模型。
     */
    @Mapping(target = "id", expression = "java(dto.getPostId() != null ? dto.getPostId() : 0L)")
    @Mapping(target = "postId", expression = "java(dto.getPostId() != null ? dto.getPostId() : 0L)")
    @Mapping(target = "status", expression = "java(dto.getPostStatus() == 1 ? com.echofeed.gateway.constant.CommunityConstants.POST_STATUS_ONLINE : com.echofeed.gateway.constant.CommunityConstants.POST_STATUS_OFFLINE)")
    @Mapping(target = "publishTime", source = "publishedAt")
    @Mapping(target = "updatedAt", source = "updatedAt")
    @Mapping(target = "realLikeCount", expression = "java((int) dto.getLikeCount())")
    @Mapping(target = "coverType", constant = "1")
    PostProjection fromFeaturedForwardItem(FeaturedForwardIndexItemDTO dto);

    /**
     * 发现流正排 DTO 基础字段映射到网关投影模型（tags 与封面回退由调用方补全）。
     */
    @Mapping(target = "id", expression = "java(dto.getPostId() != null ? dto.getPostId() : 0L)")
    @Mapping(target = "postId", expression = "java(dto.getPostId() != null ? dto.getPostId() : 0L)")
    @Mapping(target = "title", expression = "java(nonNull(dto.getTitle()))")
    @Mapping(target = "summary", expression = "java(nonNull(dto.getSummary()))")
    @Mapping(target = "status", expression = "java(hashStatusToString(dto.getStatus()))")
    @Mapping(target = "sourceAuthor", expression = "java(nonNull(dto.getAuthorName()))")
    @Mapping(target = "sourceSpace", expression = "java(nonNull(dto.getSpaceName()))")
    @Mapping(target = "sourceSpaceName", expression = "java(nonNull(dto.getSpaceName()))")
    @Mapping(target = "baseLikeCount", expression = "java((int) dto.getBaseLikeCount())")
    @Mapping(target = "realLikeCount", expression = "java((int) dto.getRealLikeCount())")
    @Mapping(target = "validView", expression = "java((int) dto.getValidViewUv())")
    @Mapping(target = "uv", expression = "java((int) dto.getValidViewUv())")
    @Mapping(target = "finishReadCount", expression = "java((int) dto.getCompleteReadUv())")
    @Mapping(target = "exposureCount", expression = "java((int) dto.getExposureCount())")
    @Mapping(target = "pinned", expression = "java(\"1\".equals(dto.getIsPinned()) || \"true\".equalsIgnoreCase(dto.getIsPinned()))")
    @Mapping(target = "coverType", expression = "java(dto.getCoverType() != 0 ? dto.getCoverType() : com.echofeed.gateway.constant.CommunityConstants.COVER_TYPE_IMAGE)")
    @Mapping(target = "postType", expression = "java((int) dto.getPostType())")
    @Mapping(target = "videoUrl", expression = "java(nonNull(dto.getVideoUrl()))")
    @Mapping(target = "targetAudience", expression = "java(copyList(dto.getTargetAudience()))")
    @Mapping(target = "tags", ignore = true)
    PostProjection fromDiscoverForwardItem(DiscoverForwardIndexItemDTO dto);

    /**
     * 帖子详情 DTO 基础字段映射到网关投影模型（媒体列表与视频覆盖由调用方补全）。
     */
    @Mapping(target = "id", expression = "java(dto.getId() != null ? dto.getId() : 0L)")
    @Mapping(target = "postId", expression = "java(dto.getPostId() != null ? dto.getPostId() : (dto.getId() != null ? dto.getId() : 0L))")
    @Mapping(target = "title", expression = "java(nonNull(dto.getTitle()))")
    @Mapping(target = "summary", expression = "java(nonNull(dto.getSummary()))")
    @Mapping(target = "content", expression = "java(nonNull(dto.getContent()))")
    @Mapping(target = "status", expression = "java((dto.getStatus() == null || dto.getStatus() == 1) ? com.echofeed.gateway.constant.CommunityConstants.POST_STATUS_ONLINE : com.echofeed.gateway.constant.CommunityConstants.POST_STATUS_OFFLINE)")
    @Mapping(target = "liked", source = "liked")
    @Mapping(target = "sourceSpace", expression = "java(nonNull(dto.getSourceSpace()))")
    @Mapping(target = "sourceSpaceId", expression = "java(dto.getSourceSpaceId() != null ? dto.getSourceSpaceId() : 0L)")
    @Mapping(target = "sourceSpaceName", expression = "java(nonNull(dto.getSourceSpaceName()))")
    @Mapping(target = "sourceAuthor", expression = "java(nonNull(dto.getSourceAuthor()))")
    @Mapping(target = "sourceAuthorAvatar", expression = "java(nonNull(dto.getSourceAuthorAvatar()))")
    @Mapping(target = "sourceAuthorName", expression = "java(nonNull(dto.getSourceAuthorName()))")
    @Mapping(target = "publishTime", source = "createdAt")
    @Mapping(target = "publishedAt", expression = "java(dto.getPublishedAt() != null ? dto.getPublishedAt() : 0L)")
    @Mapping(target = "pinExpireAt", expression = "java(resolvePinExpireAt(dto))")
    @Mapping(target = "targetAudience", expression = "java(copyList(dto.getTargetAudience()))")
    @Mapping(target = "images", ignore = true)
    @Mapping(target = "videoUrl", ignore = true)
    @Mapping(target = "videoDuration", ignore = true)
    PostProjection fromPostDetailDTO(PostDetailDTO dto);

    /**
     * 将投影基础字段映射到对外标准 FeedCardVO（场景定制字段由 {@code FeedCardAssembler} 补全）。
     */
    @Mapping(target = "title", expression = "java(nonNull(projection.getTitle()))")
    @Mapping(target = "content", expression = "java(nonNull(projection.getContent()))")
    @Mapping(target = "sourceAuthor", expression = "java(nonNull(projection.getSourceAuthor()))")
    @Mapping(target = "sourceAvatar", source = "sourceAuthorAvatar")
    @Mapping(target = "pinType", expression = "java(nonNull(projection.getPinType()))")
    @Mapping(target = "targetAudience", expression = "java(nonEmptyCopyOrNull(projection.getTargetAudience()))")
    @Mapping(target = "summary", ignore = true)
    @Mapping(target = "sourceName", ignore = true)
    @Mapping(target = "sourceSpaceName", ignore = true)
    @Mapping(target = "displayLikeCount", ignore = true)
    @Mapping(target = "pinned", ignore = true)
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "tags", ignore = true)
    @Mapping(target = "images", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "publishedAtDisplay", ignore = true)
    @Mapping(target = "anonymousEnabled", ignore = true)
    @Mapping(target = "author", ignore = true)
    @Mapping(target = "self", ignore = true)
    FeedCardVO toBaseFeedCard(PostProjection projection);

    /**
     * 将标准卡片转换为精选频道强类型视图（detail_url、images、video 与相对时间由组装器补齐）。
     */
    @Mapping(target = "sourceName", expression = "java(nonNull(card.getSourceName()))")
    @Mapping(target = "sourceAvatar", expression = "java(nonNull(card.getSourceAvatar()))")
    @Mapping(target = "liked", expression = "java(Boolean.TRUE.equals(card.getLiked()))")
    @Mapping(target = "commentsEnabled", expression = "java(card.getCommentsEnabled() == null || card.getCommentsEnabled())")
    @Mapping(target = "tags", expression = "java(copyList(card.getTags()))")
    @Mapping(target = "targetAudience", source = "targetAudience")
    @Mapping(target = "detailUrl", ignore = true)
    @Mapping(target = "images", ignore = true)
    @Mapping(target = "videoUrl", ignore = true)
    @Mapping(target = "videoDuration", ignore = true)
    @Mapping(target = "publishedAtDisplay", ignore = true)
    FeaturedFeedCardVO toFeaturedBaseCard(FeedCardVO card);

    @Named("resolvePinPostId")
    default Long resolvePinPostId(ActiveScenePinDTO dto) {
        if (dto == null) {
            return 0L;
        }
        if (dto.getPostRecordId() != null && dto.getPostRecordId() > 0L) {
            return dto.getPostRecordId();
        }
        return dto.getPostId() != null ? dto.getPostId() : 0L;
    }

    @Named("resolvePinExpireAt")
    default long resolvePinExpireAt(PostDetailDTO dto) {
        if (dto == null) {
            return 0L;
        }
        if (dto.getPinExpireAt() != null && dto.getPinExpireAt() > 0L) {
            return dto.getPinExpireAt();
        }
        return dto.getPinnedExpireAt() != null ? dto.getPinnedExpireAt() : 0L;
    }

    @Named("hashStatusToString")
    default String hashStatusToString(String raw) {
        if ("0".equals(raw) || CommunityConstants.POST_STATUS_ONLINE.equals(raw)) {
            return CommunityConstants.POST_STATUS_ONLINE;
        }
        return CommunityConstants.POST_STATUS_OFFLINE;
    }

    @Named("nonNull")
    default String nonNull(String raw) {
        return raw != null ? raw : "";
    }

    @Named("copyList")
    default <T> List<T> copyList(List<T> source) {
        return source != null ? new ArrayList<>(source) : new ArrayList<>();
    }

    @Named("nonEmptyCopyOrNull")
    default <T> List<T> nonEmptyCopyOrNull(List<T> source) {
        return (source != null && !source.isEmpty()) ? new ArrayList<>(source) : null;
    }
}
