package com.echofeed.post.comment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.comment.entity.InteractionReminderEntity;
import com.echofeed.post.comment.entity.projection.InteractionReminderProjection;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 站内互动提醒收件箱表 Mapper（对应 {@code tbl_community_interaction_reminders}）。
 */
@Mapper
public interface InteractionReminderMapper extends BaseMapper<InteractionReminderEntity> {

    int insertIgnoreConflict(InteractionReminderEntity entity);

    List<InteractionReminderProjection> selectReminderPage(
            @Param("scene") String scene,
            @Param("recipientId") long recipientId,
            @Param("beforeId") long beforeId,
            @Param("limit") int limit,
            @Param("audience") int audience
    );

    long countUnread(@Param("scene") String scene, @Param("recipientId") long recipientId);

    int markReadAll(
            @Param("scene") String scene,
            @Param("recipientId") long recipientId,
            @Param("readAt") long readAt,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    int markReadByIds(
            @Param("scene") String scene,
            @Param("recipientId") long recipientId,
            @Param("ids") List<Long> ids,
            @Param("readAt") long readAt,
            @Param("updatedAt") LocalDateTime updatedAt
    );
}
