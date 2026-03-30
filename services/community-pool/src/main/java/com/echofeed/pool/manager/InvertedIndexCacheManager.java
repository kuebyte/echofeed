package com.echofeed.pool.manager;

import com.echofeed.pool.constant.PoolRedisKeys;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.BatchOptions;
import org.redisson.api.RBatch;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RScoredSortedSetAsync;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.client.protocol.ScoredEntry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 倒排索引 ZSET 与跨索引协同缓存管理器（基于纯 Redisson + {@link StringCodec#INSTANCE}）。
 * <p>
 * 负责频道倒排 ZSET 查询/批写、帖子变更双索引 Pipeline 协同更新、受众频道切换与数据恢复批量写入。
 */
@Slf4j
@Component
public class InvertedIndexCacheManager {

    private final RedissonClient redissonClient;

    @Autowired
    public InvertedIndexCacheManager(ObjectProvider<RedissonClient> redissonClientProvider) {
        this(redissonClientProvider != null ? redissonClientProvider.getIfAvailable() : null);
    }

    public InvertedIndexCacheManager(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    /**
     * 判断 Redisson 客户端是否已装配可用。
     */
    public boolean isAvailable() {
        return redissonClient != null;
    }

    /**
     * 查询倒排 ZSET 总基数。
     */
    public long zCard(String key) {
        RedissonClient client = requireClient();
        RScoredSortedSet<String> zset = client.getScoredSortedSet(key, StringCodec.INSTANCE);
        return zset.size();
    }

    /**
     * 按分值倒序召回前 {@code limit} 个倒排成员。
     */
    public List<String> zRevRange(String key, int limit) {
        if (limit <= 0) {
            return Collections.emptyList();
        }
        RedissonClient client = requireClient();
        RScoredSortedSet<String> zset = client.getScoredSortedSet(key, StringCodec.INSTANCE);
        Collection<String> members = zset.valueRangeReversed(0, limit - 1);
        if (members == null || members.isEmpty()) {
            return Collections.emptyList();
        }
        return new ArrayList<>(members);
    }

    /**
     * 读取倒排 ZSET 全部成员及分值（供冷启动旧键迁移使用）。
     */
    public List<ScoredEntry<String>> zRangeWithScores(String key) {
        RedissonClient client = requireClient();
        RScoredSortedSet<String> zset = client.getScoredSortedSet(key, StringCodec.INSTANCE);
        Collection<ScoredEntry<String>> entries = zset.entryRange(0, -1);
        if (entries == null || entries.isEmpty()) {
            return Collections.emptyList();
        }
        return new ArrayList<>(entries);
    }

    /**
     * 判断指定 Redis 键是否存在。
     */
    public boolean exists(String key) {
        RedissonClient client = requireClient();
        return client.getKeys().countExists(key) > 0;
    }

    /**
     * 删除指定 Redis 键。
     */
    public void deleteKey(String key) {
        RedissonClient client = requireClient();
        client.getKeys().delete(key);
    }

    /**
     * 从倒排 ZSET 移除单个成员。
     */
    public void zRem(String key, String member) {
        RedissonClient client = requireClient();
        client.getScoredSortedSet(key, StringCodec.INSTANCE).remove(member);
    }

    /**
     * Pipeline 批量写入倒排 ZSET（支持 {@code NX} 幂等写入模式）。
     */
    public void zAddBatch(String key, Map<String, Double> memberScores, boolean onlyIfAbsent) {
        if (memberScores == null || memberScores.isEmpty()) {
            return;
        }
        RedissonClient client = requireClient();
        RBatch batch = client.createBatch(BatchOptions.defaults());
        RScoredSortedSetAsync<String> zset = batch.getScoredSortedSet(key, StringCodec.INSTANCE);
        for (Map.Entry<String, Double> entry : memberScores.entrySet()) {
            if (onlyIfAbsent) {
                zset.addIfAbsentAsync(entry.getValue(), entry.getKey());
            } else {
                zset.addAsync(entry.getValue(), entry.getKey());
            }
        }
        batch.execute();
    }

    /**
     * 单次 Pipeline 同步主发现流正排 Hash 与倒排 ZSET。
     */
    public void syncDiscoverPost(
            String invertedIndexKey,
            String postHashKey,
            String member,
            double score,
            Map<String, String> hashFields,
            boolean writeHash,
            boolean visible
    ) {
        RedissonClient client = requireClient();
        RBatch batch = client.createBatch(BatchOptions.defaults());
        if (writeHash && hashFields != null && !hashFields.isEmpty()) {
            batch.<String, String>getMap(postHashKey, StringCodec.INSTANCE).putAllAsync(hashFields);
        }
        RScoredSortedSetAsync<String> zset = batch.getScoredSortedSet(invertedIndexKey, StringCodec.INSTANCE);
        if (visible) {
            zset.addAsync(score, member);
        } else {
            zset.removeAsync(member);
        }
        batch.execute();
    }

    /**
     * 单次 Pipeline 同步精选频道（lite 模式）倒排 ZSET 与最小正排字段。
     */
    public void syncFeaturedPost(
            String invertedIndexKey,
            String postHashKey,
            String member,
            double score,
            boolean published,
            Map<String, String> hashFields
    ) {
        RedissonClient client = requireClient();
        RBatch batch = client.createBatch(BatchOptions.defaults());
        RScoredSortedSetAsync<String> zset = batch.getScoredSortedSet(invertedIndexKey, StringCodec.INSTANCE);
        if (published) {
            zset.addAsync(score, member);
        } else {
            zset.removeAsync(member);
        }
        if (hashFields != null && !hashFields.isEmpty()) {
            batch.<String, String>getMap(postHashKey, StringCodec.INSTANCE).putAllAsync(hashFields);
        }
        batch.execute();
    }

    /**
     * 单次 Pipeline 从倒排 ZSET 移除成员并删除正排 Hash。
     */
    public void deletePostIndex(String invertedIndexKey, String postHashKey, String member) {
        RedissonClient client = requireClient();
        RBatch batch = client.createBatch(BatchOptions.defaults());
        batch.<String>getScoredSortedSet(invertedIndexKey, StringCodec.INSTANCE).removeAsync(member);
        batch.getKeys().deleteAsync(postHashKey);
        batch.execute();
    }

    /**
     * 单次 Pipeline 执行频道受众切换：旧倒排 ZREM + 新倒排 ZADD + 可选刷新 {@code updated_at}。
     */
    public void exchangeAudienceIndex(
            String oldIndexKey,
            String newIndexKey,
            String postHashKey,
            String member,
            double score,
            Long updatedAt
    ) {
        RedissonClient client = requireClient();
        RBatch batch = client.createBatch(BatchOptions.defaults());
        batch.<String>getScoredSortedSet(oldIndexKey, StringCodec.INSTANCE).removeAsync(member);
        batch.<String>getScoredSortedSet(newIndexKey, StringCodec.INSTANCE).addAsync(score, member);
        if (updatedAt != null && updatedAt > 0) {
            batch.<String, String>getMap(postHashKey, StringCodec.INSTANCE)
                    .fastPutAsync(PoolRedisKeys.FIELD_UPDATED_AT, String.valueOf(updatedAt));
        }
        batch.execute();
    }

    /**
     * 单次 Pipeline 批量写入数据恢复任务的正排 Hash 与倒排 ZSET。
     */
    public void writeRecoveryBatch(List<RecoveryWriteEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        RedissonClient client = requireClient();
        RBatch batch = client.createBatch(BatchOptions.defaults());
        for (RecoveryWriteEntry entry : entries) {
            if (entry.forwardFields() != null && !entry.forwardFields().isEmpty()) {
                batch.<String, String>getMap(entry.postHashKey(), StringCodec.INSTANCE)
                        .putAllAsync(entry.forwardFields());
            }
            if (entry.invertedIndexKey() != null && entry.member() != null) {
                batch.<String>getScoredSortedSet(entry.invertedIndexKey(), StringCodec.INSTANCE)
                        .addAsync(entry.score(), entry.member());
            }
        }
        batch.execute();
    }

    private RedissonClient requireClient() {
        if (redissonClient == null) {
            throw new IllegalStateException("RedissonClient 不可用");
        }
        return redissonClient;
    }

    /**
     * 数据恢复单条写入项。
     */
    public record RecoveryWriteEntry(
            String postHashKey,
            Map<String, String> forwardFields,
            String invertedIndexKey,
            String member,
            double score
    ) {
    }
}
