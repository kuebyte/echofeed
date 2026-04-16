package com.echofeed.post.score.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.score.entity.ScoreMonthPublicationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * {@code tbl_score_month_publication} 表 MyBatis-Plus 数据访问 Mapper
 * （按月查询走 {@link BaseMapper} + {@code LambdaQueryWrapper}，单调推进与延迟打标定义于 {@code mapper/score/ScoreMonthPublicationMapper.xml}）。
 */
@Mapper
public interface ScoreMonthPublicationMapper extends BaseMapper<ScoreMonthPublicationEntity> {

    /**
     * 单调推进月度发布指针：仅当目标月份尚未发布或新批次 cutoff_at 不早于当前生效 cutoff_at 时覆盖。
     */
    int upsertMonotonic(@Param("entity") ScoreMonthPublicationEntity entity);

    /**
     * 批次失败时仅将早于失败批次 cutoff_at 的月份指针标记为延迟（不污染已推进的更新版本或同截止版本）。
     */
    int markDelayedIfOlderThanBatch(
            @Param("batchId") long batchId,
            @Param("months") List<LocalDate> months
    );
}
