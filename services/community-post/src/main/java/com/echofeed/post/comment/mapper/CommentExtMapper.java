package com.echofeed.post.comment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.comment.entity.CommentExtEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 评论高频计数扩展表 Mapper（对应 {@code tbl_community_comment_ext}）。
 */
@Mapper
public interface CommentExtMapper extends BaseMapper<CommentExtEntity> {

    int incrementDirectReplyCount(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    Long selectLikeCount(@Param("scene") String scene, @Param("commentId") long commentId);

    int updateLikeCountDelta(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("delta") long delta,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    int softDeleteByCommentId(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("updatedAt") LocalDateTime updatedAt
    );
}
