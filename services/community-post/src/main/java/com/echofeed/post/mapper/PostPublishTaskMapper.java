package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.post.entity.PostPublishTaskEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 定时发布任务表（{@code tbl_post_publish_tasks}）持久化 Mapper（SQL 外置至 {@code mapper/post/PostPublishTaskMapper.xml}）。
 */
@Mapper
public interface PostPublishTaskMapper extends BaseMapper<PostPublishTaskEntity> {

    List<PostPublishTaskEntity> findLatestByPostIds(@Param("postIds") Collection<Long> postIds);

    int nextGeneration(@Param("postId") long postId);

    List<PostPublishTaskEntity> claimDueTasks(
            @Param("nowSec") long nowSec,
            @Param("leaseOwner") String leaseOwner,
            @Param("leaseExpireAt") long leaseExpireAt,
            @Param("batchSize") int batchSize
    );

    int markSucceeded(
            @Param("taskId") long taskId,
            @Param("leaseOwner") String leaseOwner,
            @Param("nowSec") long nowSec
    );

    int markRetrying(
            @Param("taskId") long taskId,
            @Param("leaseOwner") String leaseOwner,
            @Param("nextAttemptAt") long nextAttemptAt,
            @Param("failureCode") String failureCode,
            @Param("failureReason") String failureReason,
            @Param("nowSec") long nowSec
    );

    int markTerminal(
            @Param("taskId") long taskId,
            @Param("leaseOwner") String leaseOwner,
            @Param("terminalStatus") short terminalStatus,
            @Param("failureCode") String failureCode,
            @Param("failureReason") String failureReason,
            @Param("nowSec") long nowSec
    );

    int cancelActiveByPostId(@Param("postId") long postId, @Param("nowSec") long nowSec);
}
