package com.echofeed.post.comment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.comment.entity.CommentAuditRecordEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 评论同步审核记录表 Mapper（对应 {@code tbl_community_comment_audit_records}）。
 */
@Mapper
public interface CommentAuditRecordMapper extends BaseMapper<CommentAuditRecordEntity> {

    /**
     * 批量写入审核审计记录（消除循环单插）。
     */
    int insertBatch(@Param("records") List<CommentAuditRecordEntity> records);

    /**
     * 查询指定评论最近 N 条审核记录（按时间倒序，支撑管理端评论详情补齐）。
     */
    List<CommentAuditRecordEntity> selectRecentByCommentId(
            @Param("scene") String scene,
            @Param("commentId") long commentId,
            @Param("limit") int limit
    );
}
