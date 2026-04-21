package com.echofeed.post.comment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.comment.entity.CommentEntity;
import com.echofeed.post.comment.entity.projection.AdminCommentProjection;
import com.echofeed.post.comment.entity.projection.AdminCommentQueryParam;
import com.echofeed.post.comment.entity.projection.CommentCursorQueryParam;
import com.echofeed.post.comment.entity.projection.CommentDeleteCountsProjection;
import com.echofeed.post.comment.entity.projection.CommentHotRowProjection;
import com.echofeed.post.comment.entity.projection.CommentRecordProjection;
import com.echofeed.post.comment.entity.projection.CommentSnapshotKeyProjection;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 评论与回复主表 Mapper（对应 {@code tbl_community_comments}，复杂 SQL 统一外置至 {@code mapper/comment/CommentMapper.xml}）。
 */
@Mapper
public interface CommentMapper extends BaseMapper<CommentEntity> {

    CommentEntity selectByRequest(
            @Param("scene") String scene,
            @Param("authorId") long authorId,
            @Param("clientRequestId") String clientRequestId
    );

    CommentEntity selectBySceneAndId(@Param("scene") String scene, @Param("id") long id);

    CommentEntity selectByScenePostAndId(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("id") long id
    );

    CommentEntity selectActiveParent(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("parentId") long parentId
    );

    List<Long> selectDistinctAnonymousNos(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("authorId") long authorId
    );

    /**
     * 在帖子状态锁内单调分配评论主键，严格保障 {@code cutoffId}/{@code snapshotId} 单调不变式。
     */
    Long nextCommentId();

    int insertIgnoreConflict(CommentEntity entity);

    CommentEntity selectForLike(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("actorId") long actorId,
            @Param("featured") boolean featured
    );

    CommentEntity lockBySceneAndIdForUpdate(@Param("scene") String scene, @Param("commentId") long commentId);

    int softDeleteFeatured(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("actorId") long actorId,
            @Param("deletedAt") long deletedAt,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    CommentDeleteCountsProjection cascadeDeleteDiscoverSubtree(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("commentId") long commentId,
            @Param("deletedAt") long deletedAt,
            @Param("deletedBy") long deletedBy,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    int updateFeaturedStatus(
            @Param("commentId") long commentId,
            @Param("featured") boolean featured,
            @Param("effectiveAt") OffsetDateTime effectiveAt,
            @Param("month") LocalDate month
    );

    int updateFeaturedAdminStatus(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("oldStatus") int oldStatus,
            @Param("expectedVersion") long expectedVersion,
            @Param("nextStatus") int nextStatus,
            @Param("nextVersion") long nextVersion,
            @Param("selectedAt") Long selectedAt,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    long countInconsistentExt(@Param("scene") String scene, @Param("postId") long postId);

    CommentSnapshotKeyProjection selectSnapshotKeys(@Param("scene") String scene, @Param("postId") long postId);

    CommentHotRowProjection selectHotComment(@Param("scene") String scene, @Param("postId") long postId);

    List<CommentRecordProjection> selectCursorPage(CommentCursorQueryParam query);

    List<CommentRecordProjection> selectRecordsByIds(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("actorId") long actorId,
            @Param("cutoffId") long cutoffId,
            @Param("ids") List<Long> ids,
            @Param("featured") boolean featured
    );

    List<CommentRecordProjection> selectReplyPreviews(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("actorId") long actorId,
            @Param("pinId") long pinId,
            @Param("hotId") long hotId,
            @Param("cutoffId") long cutoffId,
            @Param("rootIds") List<Long> rootIds
    );

    boolean existsAnyInPost(@Param("scene") String scene, @Param("postId") long postId);

    boolean existsActiveInPost(
            @Param("scene") String scene,
            @Param("postId") long postId,
            @Param("commentId") long commentId
    );

    boolean needsLikeProfile(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("actorId") long actorId
    );

    long selectMaxIdByScene(@Param("scene") String scene);

    long countAdminComments(AdminCommentQueryParam filter);

    List<AdminCommentProjection> selectAdminComments(AdminCommentQueryParam filter);

    AdminCommentProjection selectAdminCommentDetail(
            @Param("scene") String scene,
            @Param("id") long id,
            @Param("audience") int audience
    );

    boolean existsAdminComment(@Param("scene") String scene, @Param("id") long id);
}
