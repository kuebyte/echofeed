package com.echofeed.post.score.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.score.entity.ScoreCreatorMonthSnapshotEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * {@code tbl_score_creator_month_snapshot} 表 MyBatis-Plus 数据访问 Mapper
 * （按批次删除与有效创作者计数走 {@link BaseMapper} + {@code LambdaQueryWrapper}，批插与偏移分页定义于 {@code mapper/score/ScoreCreatorMonthSnapshotMapper.xml}）。
 */
@Mapper
public interface ScoreCreatorMonthSnapshotMapper extends BaseMapper<ScoreCreatorMonthSnapshotEntity> {

    /**
     * 批量插入创作者月度贡献快照。
     */
    int insertBatch(@Param("items") List<ScoreCreatorMonthSnapshotEntity> items);

    /**
     * 分页查询某批某月指定空间下净积分 > 0 的贡献创作者（按 points DESC, user_id ASC）。
     */
    List<ScoreCreatorMonthSnapshotEntity> selectPositiveCreators(
            @Param("batchId") long batchId,
            @Param("month") LocalDate month,
            @Param("spaceId") long spaceId,
            @Param("offset") int offset,
            @Param("limit") int limit
    );
}
