package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.EventOutboxEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 通用 Kafka 失败补偿表（{@code event_outbox}）持久化 Mapper（SQL 外置至 {@code mapper/post/EventOutboxMapper.xml}）。
 */
@Mapper
public interface EventOutboxMapper extends BaseMapper<EventOutboxEntity> {

    List<EventOutboxEntity> findPendingBatch(@Param("batchSize") int batchSize);

    int markSuccess(@Param("id") long id, @Param("nowSec") long nowSec);

    int incrementRetryOrFail(
            @Param("id") long id,
            @Param("maxRetries") int maxRetries,
            @Param("nowSec") long nowSec
    );
}
