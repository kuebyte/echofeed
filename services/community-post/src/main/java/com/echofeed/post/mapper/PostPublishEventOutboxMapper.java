package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.PostPublishEventOutboxEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 定时发布事务型事件发件箱（{@code tbl_post_publish_event_outbox}）持久化 Mapper
 * （SQL 外置至 {@code mapper/post/PostPublishEventOutboxMapper.xml}，含死信保护与租约围栏）。
 */
@Mapper
public interface PostPublishEventOutboxMapper extends BaseMapper<PostPublishEventOutboxEntity> {

    int insertIgnore(
            @Param("eventKey") String eventKey,
            @Param("postId") long postId,
            @Param("topic") String topic,
            @Param("payload") String payload,
            @Param("nowSec") long nowSec
    );

    List<PostPublishEventOutboxEntity> claimDueEvents(
            @Param("nowSec") long nowSec,
            @Param("leaseOwner") String leaseOwner,
            @Param("leaseExpireAt") long leaseExpireAt,
            @Param("batchSize") int batchSize,
            @Param("maxRetries") int maxRetries
    );

    int markDelivered(
            @Param("id") long id,
            @Param("leaseOwner") String leaseOwner,
            @Param("nowSec") long nowSec
    );

    int markRetry(
            @Param("id") long id,
            @Param("leaseOwner") String leaseOwner,
            @Param("nextAttemptAt") long nextAttemptAt,
            @Param("failureCode") String failureCode,
            @Param("nowSec") long nowSec
    );

    int markDeadLetter(
            @Param("id") long id,
            @Param("leaseOwner") String leaseOwner,
            @Param("deadLetterCode") String deadLetterCode,
            @Param("nowSec") long nowSec
    );
}
