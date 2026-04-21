package com.echofeed.post.comment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.comment.entity.CommentPostStateEntity;
import com.echofeed.post.comment.entity.projection.CommentPostCheckProjection;
import com.echofeed.post.comment.entity.projection.CommentSummaryProjection;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 帖子级评论统计、置顶与匿名编号状态表 Mapper（对应 {@code tbl_community_comment_post_states}）。
 */
@Mapper
public interface CommentPostStateMapper extends BaseMapper<CommentPostStateEntity> {

    CommentPostCheckProjection selectPostCheck(
            @Param("postId") long postId,
            @Param("audience") int audience,
            @Param("featured") boolean featured
    );

    CommentPostCheckProjection lockPostForShare(
            @Param("postId") long postId,
            @Param("audience") int audience,
            @Param("featured") boolean featured
    );

    CommentPostCheckProjection lockPostForSettingUpdate(@Param("postId") long postId);

    int updatePostCommentsEnabled(
            @Param("postId") long postId,
            @Param("enabled") boolean enabled,
            @Param("updatedAtSec") long updatedAtSec
    );

    int insertIgnoreConflict(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    CommentPostStateEntity lockStateForUpdate(@Param("scene") String scene, @Param("postId") long postId);

    CommentPostStateEntity selectActiveBySceneAndPostId(@Param("scene") String scene, @Param("postId") long postId);

    int updateLastAllocatedNoCas(
            @Param("id") long id,
            @Param("expectedNo") long expectedNo,
            @Param("newNo") long newNo
    );

    int incrementCounts(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("commentsDelta") int commentsDelta,
            @Param("rootsDelta") int rootsDelta,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    int adjustFeaturedCounts(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("delta") int delta,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    int updatePinnedCommentId(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("pinnedCommentId") Long pinnedCommentId,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    List<CommentSummaryProjection> selectPostSummaries(
            @Param("scene") String scene,
            @Param("postIds") List<Long> postIds,
            @Param("audience") int audience,
            @Param("featured") boolean featured
    );
}
