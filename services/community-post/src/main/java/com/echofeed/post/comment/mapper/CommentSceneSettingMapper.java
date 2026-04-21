package com.echofeed.post.comment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.comment.entity.CommentSceneSettingEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

/**
 * 频道级评论全局开关与匿名策略表 Mapper（对应 {@code tbl_community_comment_scene_settings}）。
 */
@Mapper
public interface CommentSceneSettingMapper extends BaseMapper<CommentSceneSettingEntity> {

    CommentSceneSettingEntity selectActiveByScene(@Param("scene") String scene);

    CommentSceneSettingEntity lockBySceneForShare(@Param("scene") String scene);

    CommentSceneSettingEntity lockBySceneForUpdate(@Param("scene") String scene);

    int updateWithVersionCas(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("enabled") boolean enabled,
            @Param("nextVersion") long nextVersion,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updateAnonymous") boolean updateAnonymous,
            @Param("newAnonymousEnabled") Boolean newAnonymousEnabled,
            @Param("anonymousFirstEnabledAt") OffsetDateTime anonymousFirstEnabledAt
    );
}
