package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.echofeed.post.entity.TemplateGroupEntity;
import com.echofeed.post.entity.TemplateGroupUsageRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 模板组持久化 Mapper（复杂分页、忽略大小写唯一检查与引用统计 SQL 外置至 {@code mapper/templategroup/TemplateGroupMapper.xml}）。
 */
@Mapper
public interface TemplateGroupMapper extends BaseMapper<TemplateGroupEntity> {

    long countAliveByNameIgnoreCase(@Param("name") String name, @Param("excludeId") Long excludeId);

    IPage<TemplateGroupEntity> selectAdminPage(
            IPage<TemplateGroupEntity> page,
            @Param("name") String name,
            @Param("targetAudience") Long targetAudience,
            @Param("status") Long status,
            @Param("createdAtStart") Long createdAtStart,
            @Param("createdAtEnd") Long createdAtEnd
    );

    List<TemplateGroupUsageRow> batchCountUsage(@Param("groupIds") Collection<Long> groupIds);
}
