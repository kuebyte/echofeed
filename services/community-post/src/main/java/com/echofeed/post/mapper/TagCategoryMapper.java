package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.TagCategoryEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 标签分类持久化 Mapper（纯 MyBatis-Plus {@link BaseMapper}，单表查询使用 {@code LambdaQueryWrapper}）。
 */
@Mapper
public interface TagCategoryMapper extends BaseMapper<TagCategoryEntity> {
}
