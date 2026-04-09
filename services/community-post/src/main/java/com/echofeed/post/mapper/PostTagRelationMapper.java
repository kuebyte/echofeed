package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.PostTagRelationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 帖子标签关系持久化 Mapper（批量插入外置至 {@code mapper/post/PostTagRelationMapper.xml}）。
 */
@Mapper
public interface PostTagRelationMapper extends BaseMapper<PostTagRelationEntity> {

    int batchInsert(
            @Param("postId") long postId,
            @Param("tagIds") List<Long> tagIds,
            @Param("createdAt") long createdAt
    );
}
