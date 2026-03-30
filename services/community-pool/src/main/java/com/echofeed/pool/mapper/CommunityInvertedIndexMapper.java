package com.echofeed.pool.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.pool.entity.CommunityInvertedIndexEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 社区倒排索引持久化兜底表（{@code community_post_inverted_index}）Mapper，
 * 复杂与 PG 专属 SQL 全部收敛至 {@code mapper/pool/CommunityInvertedIndexMapper.xml}。
 */
@Mapper
public interface CommunityInvertedIndexMapper extends BaseMapper<CommunityInvertedIndexEntity> {

    /**
     * 插入或更新倒排记录，冲突键 {@code (index_name, post_id)} 命中时仅刷新 {@code publish_time}。
     */
    int upsert(
            @Param("indexType") String indexType,
            @Param("indexName") String indexName,
            @Param("postId") long postId,
            @Param("publishTime") LocalDateTime publishTime
    );

    /**
     * 幂等插入单条倒排记录，已存在时静默忽略。
     */
    int insertIgnore(
            @Param("indexType") String indexType,
            @Param("indexName") String indexName,
            @Param("postId") long postId,
            @Param("publishTime") LocalDateTime publishTime
    );

    /**
     * 批量幂等插入倒排记录（XML {@code <foreach>} + {@code ON CONFLICT DO NOTHING}），供冷启动迁移批写使用。
     */
    int insertIgnoreBatch(@Param("items") List<CommunityInvertedIndexEntity> items);

    /**
     * 原子 CTE 迁移索引归属（删源行 + 插目标行 + {@code ON CONFLICT DO NOTHING}），避免撞唯一约束。
     */
    int updateIndexName(
            @Param("postId") long postId,
            @Param("oldIndexName") String oldIndexName,
            @Param("newIndexName") String newIndexName,
            @Param("newIndexType") String newIndexType
    );

    /**
     * 物理删除指定索引下的帖子记录（表内仅保留在架帖子）。
     */
    int deleteByPostId(@Param("indexName") String indexName, @Param("postId") long postId);

    /**
     * 按发布时间倒序查询倒排帖子列表（Redis 降级回源兜底）。
     */
    List<CommunityInvertedIndexEntity> findByIndexName(
            @Param("indexName") String indexName,
            @Param("limit") int limit
    );

    /**
     * 按 {@code post_id} 升序游标分页扫描（用于 Redis 倒排 ZSET 缺失时全量自愈重建）。
     */
    List<CommunityInvertedIndexEntity> findByIndexNamePageAfter(
            @Param("indexName") String indexName,
            @Param("afterPostId") long afterPostId,
            @Param("limit") int limit
    );
}
