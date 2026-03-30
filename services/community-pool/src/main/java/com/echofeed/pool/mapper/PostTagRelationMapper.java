package com.echofeed.pool.mapper;

import com.echofeed.pool.entity.PostTagJoinRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 帖子标签关系批量联查 Mapper（单次 JOIN 消除 N+1 查询，SQL 收敛至 {@code mapper/pool/PostTagRelationMapper.xml}）。
 */
@Mapper
public interface PostTagRelationMapper {

    /**
     * 按帖子 ID 集合批量联查关联标签（空集合自动短路）。
     */
    List<PostTagJoinRow> findTagsByPostIds(@Param("postIds") Collection<Long> postIds);
}
