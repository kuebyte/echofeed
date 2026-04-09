package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.PostLikeRecordEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 用户点赞帖子记录持久化 Mapper（{@code ON CONFLICT DO NOTHING} 与批量查询外置至 {@code mapper/post/PostLikeRecordMapper.xml}）。
 */
@Mapper
public interface PostLikeRecordMapper extends BaseMapper<PostLikeRecordEntity> {

    int insertIgnore(
            @Param("postId") long postId,
            @Param("userId") long userId,
            @Param("contentSource") short contentSource,
            @Param("createdAt") long createdAt
    );

    List<Long> findAllLikedPostIdsByUser(@Param("userId") long userId);

    List<Long> findLikedPostIdsByUserAndPosts(
            @Param("userId") long userId,
            @Param("postIds") Collection<Long> postIds
    );
}
