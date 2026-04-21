package com.echofeed.post.comment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.comment.entity.CommentAdminLogEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 评论管理操作审计日志表 Mapper（对应 {@code tbl_community_comment_admin_logs}）。
 */
@Mapper
public interface CommentAdminLogMapper extends BaseMapper<CommentAdminLogEntity> {

    CommentAdminLogEntity selectByRequest(
            @Param("scene") String scene,
            @Param("operatorId") long operatorId,
            @Param("clientRequestId") String clientRequestId
    );

    CommentAdminLogEntity insertIgnoreConflictReturning(CommentAdminLogEntity entity);

    CommentAdminLogEntity insertReturning(CommentAdminLogEntity entity);

    long countOperationsByComment(@Param("scene") String scene, @Param("commentId") long commentId);

    List<CommentAdminLogEntity> selectOperationsByComment(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("limit") int limit,
            @Param("offset") int offset
    );

    String selectLatestSceneOperatorName(@Param("scene") String scene);
}
