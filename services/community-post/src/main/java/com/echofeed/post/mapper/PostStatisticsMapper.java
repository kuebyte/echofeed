package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.PostStatisticsEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 帖子行为统计汇总表持久化 Mapper（SQL 外置至 {@code mapper/post/PostStatisticsMapper.xml}）。
 */
@Mapper
public interface PostStatisticsMapper extends BaseMapper<PostStatisticsEntity> {

    PostStatisticsEntity findByPostId(@Param("postId") long postId);

    List<PostStatisticsEntity> findByPostIds(@Param("postIds") Collection<Long> postIds);

    int initZeroIfMissing(@Param("postId") long postId, @Param("nowSec") long nowSec);
}
