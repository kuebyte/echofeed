package com.echofeed.pool.mq.handler;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.mapper.CommunityInvertedIndexMapper;
import com.echofeed.pool.mapper.LiteRankMapper;
import com.echofeed.pool.service.BrowseTimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.Locale;

/**
 * 帖子索引 PostgreSQL 事务持久化服务。
 * <p>
 * 严格遵循事务一致性红线：所有 PG 多表写入均收口于本独立 Bean 的 {@link Transactional} 方法内执行，
 * 事务体内绝不执行任何 Redis/Kafka/RPC 调用；待事务提交返回后，再由外层处理器执行 Redis 索引更新。
 */
@Slf4j
@Service
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
@RequiredArgsConstructor
public class PostIndexPersistenceService {

    /** PostgreSQL 外键约束违例标准 SQLSTATE */
    public static final String PG_FOREIGN_KEY_VIOLATION_SQLSTATE = "23503";

    private final CommunityInvertedIndexMapper invertedIndexMapper;
    private final LiteRankMapper liteRankMapper;

    /**
     * 在事务内同步主发现流 PG 倒排持久化表（在架 upsert，下架删除）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void syncDiscoverInverted(String indexName, long postId, boolean visible, long publishTimeUnix) {
        if (visible) {
            invertedIndexMapper.upsert(
                    PoolConstants.SCENE_DISCOVER,
                    indexName,
                    postId,
                    BrowseTimeUtils.toShanghaiLocalDateTime(publishTimeUnix)
            );
        } else {
            invertedIndexMapper.deleteByPostId(indexName, postId);
        }
    }

    /**
     * 在事务内删除主发现流 PG 倒排持久化记录。
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteDiscoverInverted(String indexName, long postId) {
        invertedIndexMapper.deleteByPostId(indexName, postId);
    }

    /**
     * 在单一数据库事务内原子同步精选频道 3 张 PG 表：
     * {@code community_post_inverted_index} + {@code community_post_rank_forward} + {@code community_post_rank_reverse}。
     * <p>
     * 遇主表帖子不存在的外键约束违例（SQLSTATE 23503）时抛出 {@link PostForeignKeyNotFoundException} 触发干净回滚，
     * 由外层处理器捕获并安全跳过脏消息。
     */
    @Transactional(rollbackFor = Exception.class)
    public void syncFeaturedPublished(
            String indexName,
            long postId,
            long publishTime,
            int realLikeCount,
            boolean resetLikeCount
    ) {
        try {
            invertedIndexMapper.upsert(
                    PoolConstants.SCENE_FEATURED,
                    indexName,
                    postId,
                    BrowseTimeUtils.toShanghaiLocalDateTime(publishTime)
            );
        } catch (RuntimeException ex) {
            if (isForeignKeyViolation(ex)) {
                throw new PostForeignKeyNotFoundException(postId, ex);
            }
            throw ex;
        }
        if (liteRankMapper != null) {
            liteRankMapper.upsertForward(
                    postId,
                    publishTime,
                    resetLikeCount ? 0 : realLikeCount,
                    (short) PoolConstants.POST_STATUS_PUBLISHED,
                    resetLikeCount
            );
            liteRankMapper.upsertReverse(
                    indexName,
                    postId,
                    publishTime,
                    PoolConstants.SHELF_STATUS_ON_SHELF
            );
        }
    }

    /**
     * 在单一数据库事务内原子下架精选频道 3 张 PG 表记录。
     */
    @Transactional(rollbackFor = Exception.class)
    public void syncFeaturedOffline(String indexName, long postId, long publishTime, int realLikeCount) {
        invertedIndexMapper.deleteByPostId(indexName, postId);
        if (liteRankMapper != null) {
            liteRankMapper.upsertForward(
                    postId,
                    publishTime,
                    realLikeCount,
                    (short) PoolConstants.POST_STATUS_UNPUBLISHED,
                    false
            );
            liteRankMapper.upsertReverse(
                    indexName,
                    postId,
                    publishTime,
                    PoolConstants.SHELF_STATUS_OFF_SHELF
            );
        }
    }

    /**
     * 在单一数据库事务内原子删除精选频道 3 张 PG 表记录。
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteFeaturedAll(String indexName, long postId) {
        invertedIndexMapper.deleteByPostId(indexName, postId);
        if (liteRankMapper != null) {
            liteRankMapper.deleteForward(postId);
            liteRankMapper.deleteReverse(indexName, postId);
        }
    }

    /**
     * 受众迁出精选频道时仅删除 PG 倒排与轻量倒排记录，绝不删除共享正排数据。
     */
    @Transactional(rollbackFor = Exception.class)
    public void removeFeaturedReverseOnly(String indexName, long postId) {
        invertedIndexMapper.deleteByPostId(indexName, postId);
        if (liteRankMapper != null) {
            liteRankMapper.deleteReverse(indexName, postId);
        }
    }

    /**
     * 在事务内原子迁移 PG 倒排表索引归属。
     */
    @Transactional(rollbackFor = Exception.class)
    public void exchangeInvertedIndex(long postId, String oldIndexName, String newIndexName, String newIndexType) {
        invertedIndexMapper.updateIndexName(postId, oldIndexName, newIndexName, newIndexType);
    }

    /**
     * 在事务内更新轻量正排表点赞计数。
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateFeaturedLikeCount(long postId, int realLikeCount) {
        if (liteRankMapper != null) {
            liteRankMapper.updateForwardLikeCount(postId, realLikeCount);
        }
    }

    /**
     * 优先基于 JDBC {@link SQLException#getSQLState()} 判断 PostgreSQL 外键约束冲突（SQLSTATE 23503），
     * 并兼容包装异常消息中的 23503 / foreign key constraint 特征。
     */
    public static boolean isForeignKeyViolation(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof SQLException sqlEx
                    && PG_FOREIGN_KEY_VIOLATION_SQLSTATE.equals(sqlEx.getSQLState())) {
                return true;
            }
            String msg = cursor.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains(PG_FOREIGN_KEY_VIOLATION_SQLSTATE) || lower.contains("foreign key constraint")) {
                    return true;
                }
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    /**
     * 标识因主表帖子不存在触发 PG 外键约束违例（SQLSTATE 23503）的安全跳过异常。
     */
    public static class PostForeignKeyNotFoundException extends RuntimeException {
        private final long postId;

        public PostForeignKeyNotFoundException(long postId, Throwable cause) {
            super("post_id=" + postId + " 触发 PG 外键约束违例(23503)", cause);
            this.postId = postId;
        }

        public long getPostId() {
            return postId;
        }
    }
}
