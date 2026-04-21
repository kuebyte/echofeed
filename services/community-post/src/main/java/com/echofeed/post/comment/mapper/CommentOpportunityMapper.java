package com.echofeed.post.comment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.comment.entity.CommentOpportunityEntity;
import com.echofeed.post.comment.entity.projection.CommentOpportunityProjection;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 精选频道一次性发评机会终态账本 Mapper（对应 {@code tbl_community_comment_opportunities}）。
 */
@Mapper
public interface CommentOpportunityMapper extends BaseMapper<CommentOpportunityEntity> {

    boolean existsOpportunity(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("userId") long userId
    );

    int insertIgnoreConflict(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("userId") long userId,
            @Param("createdAt") LocalDateTime createdAt
    );

    List<CommentOpportunityProjection> selectByPostIdsAndUser(
            @Param("scene") String scene,
            @Param("postIds") List<Long> postIds,
            @Param("userId") long userId
    );
}
