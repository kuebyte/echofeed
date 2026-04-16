package com.echofeed.post.score.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.score.entity.ScoreSnapshotBatchEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;

/**
 * {@code tbl_score_snapshot_batch} 表 MyBatis-Plus 数据访问 Mapper
 * （批次成功/失败状态更新走 {@link BaseMapper} + {@code LambdaUpdateWrapper}，PG 抢占与僵死超时回收定义于 {@code mapper/score/ScoreSnapshotBatchMapper.xml}）。
 */
@Mapper
public interface ScoreSnapshotBatchMapper extends BaseMapper<ScoreSnapshotBatchEntity> {

    /**
     * 抢占同一 cutoff_at 的快照生成批次：新建、覆盖已失败批次、或回收超过超时阈值的僵死 RUNNING 批次时返回批次 ID，否则返回 null。
     */
    Long startBatch(
            @Param("cutoffAt") Instant cutoffAt,
            @Param("runningStatus") short runningStatus,
            @Param("monthsLiteral") String monthsLiteral,
            @Param("startedAt") Instant startedAt,
            @Param("failedStatus") short failedStatus,
            @Param("staleBefore") Instant staleBefore
    );
}
