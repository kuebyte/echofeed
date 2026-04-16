package com.echofeed.post.score.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.score.entity.ScoreCreatorMonthSnapshotEntity;
import com.echofeed.post.score.entity.ScoreLedgerEntity;
import com.echofeed.post.score.entity.ScoreLedgerSummaryRow;
import com.echofeed.post.score.entity.ScoreLedgerViewRow;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * {@code tbl_score_ledger} 表 MyBatis-Plus 数据访问 Mapper
 * （单内容明细查走 {@link BaseMapper} + {@code LambdaQueryWrapper}，PG 幂等写、月度聚合下推与联表分页定义于 {@code mapper/score/ScoreLedgerMapper.xml}）。
 */
@Mapper
public interface ScoreLedgerMapper extends BaseMapper<ScoreLedgerEntity> {

    /**
     * 按全局唯一幂等键只追加写入积分账本行，冲突时返回 0 供事务识别并发冲突。
     */
    int insertIdempotent(@Param("entity") ScoreLedgerEntity entity);

    /**
     * 单条 SQL 同时统计指定月份及截止时刻内满足筛选条件的账本总条数与净积分和。
     */
    ScoreLedgerSummaryRow summarizeMonthLedger(
            @Param("month") LocalDate month,
            @Param("cutoffAt") Instant cutoffAt,
            @Param("spaceId") Long spaceId,
            @Param("spaceNamePattern") String spaceNamePattern,
            @Param("contentType") Short contentType
    );

    /**
     * 分页查询满足筛选条件的账本主键 ID（按 origin_occurred_at DESC, content_id ASC, id ASC）。
     */
    List<Long> selectMonthLedgerIds(
            @Param("month") LocalDate month,
            @Param("cutoffAt") Instant cutoffAt,
            @Param("spaceId") Long spaceId,
            @Param("spaceNamePattern") String spaceNamePattern,
            @Param("contentType") Short contentType,
            @Param("offset") int offset,
            @Param("limit") int limit
    );

    /**
     * 按账本 ID 列表联查帖子标题/评论正文摘要与当前内容删除状态。
     */
    List<ScoreLedgerViewRow> selectLedgerViewsByIds(@Param("ids") List<Long> ids);

    /**
     * PG 侧下推月度空间贡献汇总（按 {@code attributed_month = month AND occurred_at < cutoff} 执行 GROUP BY 聚合，消除全表账本 OOM）。
     */
    List<ScoreSpaceMonthSnapshotEntity> aggregateSpaceSnapshots(
            @Param("month") LocalDate month,
            @Param("cutoff") Instant cutoff
    );

    /**
     * PG 侧下推月度创作者贡献汇总（按 {@code attributed_month = month AND occurred_at < cutoff} 执行 GROUP BY 聚合）。
     */
    List<ScoreCreatorMonthSnapshotEntity> aggregateCreatorSnapshots(
            @Param("month") LocalDate month,
            @Param("cutoff") Instant cutoff
    );
}
