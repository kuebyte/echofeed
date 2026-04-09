package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.PostScenePinEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 多场景置顶表（{@code tbl_post_scene_pins}）持久化 Mapper（SQL 外置至 {@code mapper/post/PostScenePinMapper.xml}）。
 */
@Mapper
public interface PostScenePinMapper extends BaseMapper<PostScenePinEntity> {

    List<PostScenePinEntity> findActiveByScene(@Param("scene") String scene, @Param("nowSec") long nowSec);

    List<PostScenePinEntity> findActiveByPost(@Param("postRecordId") long postRecordId, @Param("nowSec") long nowSec);

    PostScenePinEntity findActiveBySceneAndPost(
            @Param("scene") String scene,
            @Param("postRecordId") long postRecordId,
            @Param("nowSec") long nowSec
    );

    List<PostScenePinEntity> findActiveBySceneAndPosts(
            @Param("scene") String scene,
            @Param("postIds") Collection<Long> postIds,
            @Param("nowSec") long nowSec
    );

    int upsertPin(PostScenePinEntity entity);
}
