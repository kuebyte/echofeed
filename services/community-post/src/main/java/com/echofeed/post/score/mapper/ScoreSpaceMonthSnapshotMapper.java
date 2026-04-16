package com.echofeed.post.score.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * {@code tbl_score_space_month_snapshot} 表 MyBatis-Plus 数据访问 Mapper
 * （按批次删除与单空间查询走 {@link BaseMapper} + {@code LambdaQueryWrapper}，批量插入与 NULLS LAST 排序查询定义于 {@code mapper/score/ScoreSpaceMonthSnapshotMapper.xml}）。
 */
@Mapper
public interface ScoreSpaceMonthSnapshotMapper extends BaseMapper<ScoreSpaceMonthSnapshotEntity> {

    /**
     * 批量插入空间月度贡献快照。
     */
    int insertBatch(@Param("items") List<ScoreSpaceMonthSnapshotEntity> items);

    /**
     * 查询某批某月空间快照列表（按 rank ASC NULLS LAST, total_points DESC, space_id ASC；limit &lt;= 0 时不截断）。
     */
    List<ScoreSpaceMonthSnapshotEntity> selectSnapshots(
            @Param("batchId") long batchId,
            @Param("month") LocalDate month,
            @Param("keywordPattern") String keywordPattern,
            @Param("offset") int offset,
            @Param("limit") int limit
    );
}
