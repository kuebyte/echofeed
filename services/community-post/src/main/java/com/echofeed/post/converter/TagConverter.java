package com.echofeed.post.converter;

import com.echofeed.post.entity.PostTagRow;
import com.echofeed.post.entity.TagCategoryEntity;
import com.echofeed.post.entity.TagEntity;
import com.echofeed.post.enums.TagStatus;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.vo.tag.TagCategoryVO;
import com.echofeed.post.vo.tag.TagChildVO;
import com.echofeed.post.vo.tag.TagVO;
import com.echofeed.post.vo.tag.TagWithCountVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

/**
 * 标签对象 MapStruct 转换器。
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface TagConverter {

    TagConverter INSTANCE = Mappers.getMapper(TagConverter.class);

    @Mapping(target = "targetAudience", expression = "java(entity.getTargetAudience() != null ? entity.getTargetAudience() : com.echofeed.post.enums.TargetAudience.GENERAL.getCode())")
    @Mapping(target = "sortOrder", expression = "java(entity.getSortOrder() != null ? entity.getSortOrder() : 0)")
    @Mapping(target = "createdAt", expression = "java(entity.getCreatedAt() != null ? entity.getCreatedAt() : 0L)")
    TagCategoryVO toCategoryVO(TagCategoryEntity entity);

    @Mapping(target = "status", expression = "java(entity.getStatus() != null ? entity.getStatus() : com.echofeed.post.enums.TagStatus.ENABLED.getCode())")
    @Mapping(target = "targetAudience", expression = "java(entity.getTargetAudience() != null ? entity.getTargetAudience() : com.echofeed.post.enums.TargetAudience.GENERAL.getCode())")
    @Mapping(target = "useCount", source = "useCount")
    @Mapping(target = "createdAt", expression = "java(entity.getCreatedAt() != null ? entity.getCreatedAt() : 0L)")
    @Mapping(target = "updatedAt", expression = "java(entity.getUpdatedAt() != null ? entity.getUpdatedAt() : 0L)")
    TagWithCountVO toTagWithCountVO(TagEntity entity, long useCount);

    @Mapping(target = "id", source = "tagId")
    @Mapping(target = "name", source = "tagName")
    @Mapping(target = "categoryId", source = "categoryId")
    TagVO toTagVO(PostTagRow row);

    @Mapping(target = "targetAudience", expression = "java(entity.getTargetAudience() != null ? entity.getTargetAudience() : com.echofeed.post.enums.TargetAudience.GENERAL.getCode())")
    TagChildVO toTagChildVO(TagEntity entity);
}
