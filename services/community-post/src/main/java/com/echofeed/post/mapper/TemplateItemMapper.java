package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.TemplateItemEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 模板组子条目持久化 Mapper（批量插入与最大排序号 SQL 外置至 {@code mapper/templategroup/TemplateItemMapper.xml}）。
 */
@Mapper
public interface TemplateItemMapper extends BaseMapper<TemplateItemEntity> {

    int batchInsert(@Param("items") List<TemplateItemEntity> items);

    long findMaxSortOrder(@Param("groupId") long groupId);
}
