package com.echofeed.post.converter;

import com.echofeed.post.entity.TemplateGroupEntity;
import com.echofeed.post.entity.TemplateItemEntity;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.enums.TemplateGroupStatus;
import com.echofeed.post.vo.templategroup.TemplateGroupVO;
import com.echofeed.post.vo.templategroup.TemplateItemVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

import java.util.List;

/**
 * 模板组对象 MapStruct 转换器。
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface TemplateGroupConverter {

    TemplateGroupConverter INSTANCE = Mappers.getMapper(TemplateGroupConverter.class);

    @Mapping(target = "sortOrder", expression = "java(entity.getSortOrder() != null ? entity.getSortOrder() : 0L)")
    TemplateItemVO toItemVO(TemplateItemEntity entity);

    List<TemplateItemVO> toItemVOList(List<TemplateItemEntity> entities);

    @Mapping(target = "usageCount", source = "usageCount")
    @Mapping(target = "targetAudience", expression = "java(entity.getTargetAudience() != null ? entity.getTargetAudience() : (long) com.echofeed.post.enums.TargetAudience.DISCOVER.getCode())")
    @Mapping(target = "status", expression = "java(entity.getStatus() != null ? entity.getStatus() : (long) com.echofeed.post.enums.TemplateGroupStatus.ENABLED.getCode())")
    @Mapping(target = "items", expression = "java(items != null ? items : java.util.List.of())")
    @Mapping(target = "createdAt", expression = "java(entity.getCreatedAt() != null ? entity.getCreatedAt() : 0L)")
    @Mapping(target = "updatedAt", expression = "java(entity.getUpdatedAt() != null ? entity.getUpdatedAt() : 0L)")
    TemplateGroupVO toGroupVO(TemplateGroupEntity entity, long usageCount, List<TemplateItemVO> items);
}
