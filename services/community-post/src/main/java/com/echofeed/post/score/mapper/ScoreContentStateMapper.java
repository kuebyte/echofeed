package com.echofeed.post.score.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.score.entity.ScoreContentStateEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;

/**
 * {@code tbl_score_content_state} 表 MyBatis-Plus 数据访问 Mapper
 * （简单单表查询走 {@link BaseMapper} 与 {@code LambdaQueryWrapper}，PG 幂等写/乐观锁/联表查询定义于 {@code mapper/score/ScoreContentStateMapper.xml}）。
 */
@Mapper
public interface ScoreContentStateMapper extends BaseMapper<ScoreContentStateEntity> {

    /**
     * 幂等插入首次计分状态行（唯一键冲突时忽略并返回 0，交由上层判并发冲突回滚重试）。
     */
    int insertIdempotent(@Param("entity") ScoreContentStateEntity entity);

    /**
     * 基于乐观锁版本号条件更新内容积分状态并原子递增 version。
     */
    int updateStatusWithVersion(
            @Param("contentType") short contentType,
            @Param("contentId") long contentId,
            @Param("source") short source,
            @Param("prevVersion") int prevVersion,
            @Param("newStatus") short newStatus,
            @Param("updatedAt") Instant updatedAt
    );

    /**
     * 查询已软删除但计分状态尚未终结的评论 ID（级联删除子回复兜底对账）。
     */
    List<Long> selectDeletedCommentsStillScored();
}
