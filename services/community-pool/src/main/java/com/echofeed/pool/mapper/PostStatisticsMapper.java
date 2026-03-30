package com.echofeed.pool.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.pool.entity.PostStatisticsEntity;
import com.echofeed.pool.entity.PostStatsBatchItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 帖子统计汇总表 Mapper（含只读批量查询与防外键毒丸批量自增 UPSERT，SQL 收敛至 {@code mapper/pool/PostStatisticsMapper.xml}）。
 */
@Mapper
public interface PostStatisticsMapper extends BaseMapper<PostStatisticsEntity> {

    /**
     * 批量查询帖子统计汇总记录（空集合自动短路）。
     */
    List<PostStatisticsEntity> findByPostIds(@Param("postIds") Collection<Long> postIds);

    /**
     * 分块防外键毒丸批量自增 UPSERT（通过 {@code VALUES JOIN posts} 过滤已删帖，避免外键冲突阻塞消费）。
     */
    int incrementCountersBatch(@Param("items") List<PostStatsBatchItem> items);
}
