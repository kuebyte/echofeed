package com.echofeed.post.score.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.score.entity.ScoreCommentRow;
import com.echofeed.post.score.entity.ScoreContentFeatureRow;
import com.echofeed.post.score.entity.ScorePostRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 积分模块跨内容表只读投影与精选字段更新 Mapper（复杂查询与 PG 语法全部定义于 {@code mapper/score/ScoreContentMapper.xml}）。
 */
@Mapper
public interface ScoreContentMapper extends BaseMapper<PostEntity> {

    /**
     * 读取单篇帖子计分所需的当前事实字段。
     */
    ScorePostRow selectPostRow(@Param("id") long id);

    /**
     * 游标分页批量读取创作者来源（content_source = 1）帖子计分事实行，用于全量对账分片扫描。
     */
    List<ScorePostRow> selectCreatorPostBatch(@Param("afterId") long afterId, @Param("limit") int limit);

    /**
     * 读取单条评论计分所需的当前事实字段。
     */
    ScoreCommentRow selectCommentRow(@Param("id") long id);

    /**
     * 游标分页批量读取主发现流（scene = 'discover'）评论计分事实行，用于全量对账分片扫描。
     */
    List<ScoreCommentRow> selectDiscoverCommentBatch(@Param("afterId") long afterId, @Param("limit") int limit);

    /**
     * 按 ID 集合批量读取评论计分事实行（级联删除补偿对账批处理使用）。
     */
    List<ScoreCommentRow> selectCommentRowsByIds(@Param("ids") List<Long> ids);

    /**
     * 设置/取消帖子精选（仅未删除、创作者或官方运营来源；精选要求已发布 status=1，下架后允许取消精选；首次精选时间只写一次）。
     */
    int updatePostFeatured(
            @Param("id") long id,
            @Param("featured") boolean featured,
            @Param("now") Instant now,
            @Param("month") LocalDate month
    );

    /**
     * 设置/取消主发现流评论精选（仅 scene='discover' 且未删除；精选要求 status=1，隐藏后允许取消精选；首次精选时间只写一次）。
     */
    int updateCommentFeatured(
            @Param("id") long id,
            @Param("featured") boolean featured,
            @Param("now") Instant now,
            @Param("month") LocalDate month
    );

    /**
     * 批量查询帖子精选元数据与当前实时有效累计积分。
     */
    List<ScoreContentFeatureRow> selectPostContentFeatures(@Param("ids") List<Long> ids);

    /**
     * 批量查询评论精选元数据与当前实时有效累计积分。
     */
    List<ScoreContentFeatureRow> selectCommentContentFeatures(@Param("ids") List<Long> ids);

    /**
     * 分页查询空间某月实时可见的精选帖子主键 ID（仅查 {@code id} 列，降低传输开销）。
     */
    List<Long> selectFeaturedPostIds(
            @Param("month") LocalDate month,
            @Param("spaceId") long spaceId,
            @Param("offset") int offset,
            @Param("limit") int limit
    );

    /**
     * 统计空间某月实时可见的精选帖子总数（与 {@link #selectFeaturedPostIds} 复用同一 WHERE 片段）。
     */
    long countFeaturedPosts(
            @Param("month") LocalDate month,
            @Param("spaceId") long spaceId
    );
}
