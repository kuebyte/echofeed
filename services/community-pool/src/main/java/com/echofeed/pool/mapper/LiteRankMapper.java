package com.echofeed.pool.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 轻量排序频道 PG 持久化正排表（{@code community_post_rank_forward}）与倒排表（{@code community_post_rank_reverse}）Mapper，
 * PG {@code ON CONFLICT} 语法 SQL 全部收敛至 {@code mapper/pool/LiteRankMapper.xml}。
 */
@Mapper
public interface LiteRankMapper {

    /**
     * 幂等写入或更新轻量排序正排表。
     */
    int upsertForward(
            @Param("postId") long postId,
            @Param("publishTime") long publishTime,
            @Param("realLikeCount") int realLikeCount,
            @Param("status") short status,
            @Param("updateLikeCount") boolean updateLikeCount
    );

    /**
     * 更新轻量正排表的真实点赞数。
     */
    int updateForwardLikeCount(@Param("postId") long postId, @Param("realLikeCount") int realLikeCount);

    /**
     * 删除轻量正排表中的指定帖子记录。
     */
    int deleteForward(@Param("postId") long postId);

    /**
     * 幂等写入或更新轻量排序倒排表。
     */
    int upsertReverse(
            @Param("rankName") String rankName,
            @Param("postId") long postId,
            @Param("publishTime") long publishTime,
            @Param("offlineStatus") short offlineStatus
    );

    /**
     * 删除轻量倒排表中的指定记录。
     */
    int deleteReverse(@Param("rankName") String rankName, @Param("postId") long postId);
}
