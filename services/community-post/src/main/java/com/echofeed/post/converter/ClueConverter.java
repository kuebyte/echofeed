package com.echofeed.post.converter;

import com.echofeed.post.entity.ClueEntity;
import com.echofeed.post.enums.ClueContactType;
import com.echofeed.post.enums.ClueStatus;
import com.echofeed.post.enums.ContentSource;
import com.echofeed.post.vo.clue.ClueDetailVO;
import com.echofeed.post.vo.clue.ClueSummaryVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

/**
 * 投稿线索对象 MapStruct 转换器。
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface ClueConverter {

    ClueConverter INSTANCE = Mappers.getMapper(ClueConverter.class);

    @Mapping(target = "anonymousEnabled", expression = "java(Boolean.TRUE.equals(entity.getAnonymousEnabled()))")
    @Mapping(target = "description", expression = "java(nonNull(entity.getDescription()))")
    @Mapping(target = "contactType", expression = "java(entity.getContactType() != null ? entity.getContactType() : com.echofeed.post.enums.ClueContactType.PHONE.getCode())")
    @Mapping(target = "contactValue", expression = "java(nonNull(entity.getContactValue()))")
    @Mapping(target = "status", expression = "java(entity.getStatus() != null ? entity.getStatus() : com.echofeed.post.enums.ClueStatus.PENDING.getCode())")
    @Mapping(target = "contentSource", expression = "java(entity.getContentSource() != null ? entity.getContentSource() : com.echofeed.post.enums.ContentSource.CREATOR.getCode())")
    @Mapping(target = "intentTags", expression = "java(entity.getIntentTags() != null ? entity.getIntentTags() : java.util.List.of())")
    @Mapping(target = "authorName", expression = "java(nonNull(entity.getAuthorName()))")
    @Mapping(target = "spaceName", expression = "java(nonNull(entity.getSpaceName()))")
    @Mapping(target = "operatorName", expression = "java(nonNull(entity.getOperator()))")
    @Mapping(target = "createdAt", expression = "java(entity.getCreatedAt() != null ? entity.getCreatedAt() : 0L)")
    ClueSummaryVO toSummaryVO(ClueEntity entity);

    @Mapping(target = "anonymousEnabled", expression = "java(Boolean.TRUE.equals(entity.getAnonymousEnabled()))")
    @Mapping(target = "description", expression = "java(nonNull(entity.getDescription()))")
    @Mapping(target = "contactType", expression = "java(entity.getContactType() != null ? entity.getContactType() : com.echofeed.post.enums.ClueContactType.PHONE.getCode())")
    @Mapping(target = "contactValue", expression = "java(nonNull(entity.getContactValue()))")
    @Mapping(target = "status", expression = "java(entity.getStatus() != null ? entity.getStatus() : com.echofeed.post.enums.ClueStatus.PENDING.getCode())")
    @Mapping(target = "contentSource", expression = "java(entity.getContentSource() != null ? entity.getContentSource() : com.echofeed.post.enums.ContentSource.CREATOR.getCode())")
    @Mapping(target = "intentTags", expression = "java(entity.getIntentTags() != null ? entity.getIntentTags() : java.util.List.of())")
    @Mapping(target = "authorName", expression = "java(nonNull(entity.getAuthorName()))")
    @Mapping(target = "spaceName", expression = "java(nonNull(entity.getSpaceName()))")
    @Mapping(target = "operatorName", expression = "java(nonNull(entity.getOperator()))")
    @Mapping(target = "createdAt", expression = "java(entity.getCreatedAt() != null ? entity.getCreatedAt() : 0L)")
    @Mapping(target = "images", expression = "java(entity.getImages() != null ? entity.getImages() : java.util.List.of())")
    @Mapping(target = "operatorNote", expression = "java(nonNull(entity.getOperatorNote()))")
    @Mapping(target = "updatedAt", expression = "java(entity.getUpdatedAt() != null ? entity.getUpdatedAt() : 0L)")
    ClueDetailVO toDetailVO(ClueEntity entity);

    @Named("nonNull")
    default String nonNull(String s) {
        return s != null ? s : "";
    }
}
