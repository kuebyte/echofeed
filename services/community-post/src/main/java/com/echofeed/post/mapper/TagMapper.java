package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.PostTagRow;
import com.echofeed.post.entity.TagEntity;
import com.echofeed.post.entity.TagUseCountRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 社区标签持久化 Mapper（复杂条件检索与关联统计 SQL 外置至 {@code mapper/tag/TagMapper.xml}）。
 */
@Mapper
public interface TagMapper extends BaseMapper<TagEntity> {

    List<TagEntity> listAlive(
            @Param("categoryId") Long categoryId,
            @Param("name") String name,
            @Param("status") Integer status,
            @Param("targetAudience") Integer targetAudience
    );

    long countActiveUsageByTagId(@Param("tagId") long tagId);

    List<TagUseCountRow> batchCountActiveUsage(@Param("tagIds") Collection<Long> tagIds);

    List<PostTagRow> batchFindByPostIds(@Param("postIds") Collection<Long> postIds);
}
