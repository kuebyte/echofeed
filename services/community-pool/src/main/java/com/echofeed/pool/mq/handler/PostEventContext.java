package com.echofeed.pool.mq.handler;

import com.echofeed.pool.manager.PostMetadataLoader.DiscoverMetadataBundle;
import lombok.Getter;

/**
 * 帖子事件批次处理共享上下文：携带预加载的主发现流元数据与本批次存储错误状态汇总。
 */
@Getter
public class PostEventContext {

    private final DiscoverMetadataBundle discoverBatch;
    private final RuntimeException discoverBatchErr;
    private boolean dbFailed;
    private boolean redisFailed;
    private int skipAudience;

    public PostEventContext(DiscoverMetadataBundle discoverBatch, RuntimeException discoverBatchErr) {
        this.discoverBatch = discoverBatch;
        this.discoverBatchErr = discoverBatchErr;
    }

    public void markDbFailed() {
        this.dbFailed = true;
    }

    public void markRedisFailed() {
        this.redisFailed = true;
    }

    public void markStorageFailure(StorageException ex) {
        if (ex.isRedis()) {
            this.redisFailed = true;
        } else {
            this.dbFailed = true;
        }
    }

    public void incrementSkipAudience() {
        this.skipAudience++;
    }

    public boolean hasFailure() {
        return dbFailed || redisFailed;
    }

    /**
     * 区分 PG 与 Redis 故障类型的内部存储异常。
     */
    @Getter
    public static class StorageException extends RuntimeException {
        private final boolean redis;

        private StorageException(boolean redis, String message, Throwable cause) {
            super(message, cause);
            this.redis = redis;
        }

        public static StorageException db(String msg, Throwable cause) {
            return new StorageException(false, msg, cause);
        }

        public static StorageException redis(String msg, Throwable cause) {
            return new StorageException(true, msg, cause);
        }
    }
}
