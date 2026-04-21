package com.echofeed.post.comment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.comment.entity.CommentLikeEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 评论点赞关系表 Mapper（对应 {@code tbl_community_comment_likes}）。
 */
@Mapper
public interface CommentLikeMapper extends BaseMapper<CommentLikeEntity> {

    Integer selectDeletedFlag(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("userId") long userId
    );

    int upsertLike(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("userId") long userId,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("deleted") int deleted
    );

    int softDeleteByCommentId(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("updatedAt") LocalDateTime updatedAt
    );
}
