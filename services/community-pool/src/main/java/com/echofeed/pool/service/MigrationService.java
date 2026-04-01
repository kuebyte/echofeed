package com.echofeed.pool.service;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.CommunityInvertedIndexEntity;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.mapper.CommunityInvertedIndexMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.client.protocol.ScoredEntry;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 冷启动旧版倒排索引兼容迁移服务（仅在 {@code all} / {@code api} Profile 下装配）：
 * 若检测到旧版倒排 ZSET（{@code community:scene:discover:inverted}），先通过 XML {@code insertIgnoreBatch}
 * 分批幂等写入 PG 倒排表，再使用 {@code ZADD NX} 迁移到标准键 {@code community:feed:inverted:discover}。
 */
@Slf4j
@Service
@ConditionalOnPoolRole(PoolRole.API)
@RequiredArgsConstructor
public class MigrationService {

    private static final int MIGRATION_BATCH_SIZE = 500;

    private final InvertedIndexCacheManager invertedIndexCacheManager;
    private final CommunityInvertedIndexMapper invertedIndexMapper;

    /**
     * 按需执行旧版主发现流倒排索引幂等迁移，返回迁移的条目数。
     */
    public int migrateDiscoverInvertedIfNeeded() {
        if (invertedIndexCacheManager == null || !invertedIndexCacheManager.isAvailable()) {
            log.debug("[pool-migration] Redis 不可用，跳过旧版倒排索引检查");
            return 0;
        }
        if (!invertedIndexCacheManager.exists(PoolRedisKeys.LEGACY_DISCOVER_INVERTED_KEY)) {
            log.debug("[pool-migration] 未发现旧版倒排键 {}，无需迁移", PoolRedisKeys.LEGACY_DISCOVER_INVERTED_KEY);
            return 0;
        }

        List<ScoredEntry<String>> entries = invertedIndexCacheManager.zRangeWithScores(PoolRedisKeys.LEGACY_DISCOVER_INVERTED_KEY);
        if (entries.isEmpty()) {
            log.info("[pool-migration] 旧版倒排键 {} 为空，跳过迁移", PoolRedisKeys.LEGACY_DISCOVER_INVERTED_KEY);
            return 0;
        }

        log.info("[pool-migration] 检测到旧版倒排键 {}，开始批量幂等迁移: count={}",
                PoolRedisKeys.LEGACY_DISCOVER_INVERTED_KEY, entries.size());

        // 顺序不变量：先 PG（XML insertIgnoreBatch ON CONFLICT DO NOTHING）后 Redis（ZADD NX）
        int migrated = 0;
        Map<String, Double> redisScores = new LinkedHashMap<>(entries.size());
        for (int i = 0; i < entries.size(); i += MIGRATION_BATCH_SIZE) {
            int end = Math.min(i + MIGRATION_BATCH_SIZE, entries.size());
            List<CommunityInvertedIndexEntity> batchItems = new ArrayList<>(end - i);
            for (int j = i; j < end; j++) {
                ScoredEntry<String> entry = entries.get(j);
                long postId = Long.parseLong(entry.getValue());
                long publishTimeSec = entry.getScore() != null ? entry.getScore().longValue() : 0L;

                CommunityInvertedIndexEntity item = new CommunityInvertedIndexEntity();
                item.setIndexType(PoolConstants.SCENE_DISCOVER);
                item.setIndexName(PoolRedisKeys.DISCOVER_INVERTED_INDEX);
                item.setPostId(postId);
                item.setPublishTime(BrowseTimeUtils.toShanghaiLocalDateTime(publishTimeSec));
                batchItems.add(item);

                redisScores.put(entry.getValue(), entry.getScore() != null ? entry.getScore() : 0.0);
                migrated++;
            }
            if (!batchItems.isEmpty()) {
                invertedIndexMapper.insertIgnoreBatch(batchItems);
            }
            log.info("[pool-migration] PG 迁移批次完成: {}/{}", end, entries.size());
        }

        invertedIndexCacheManager.zAddBatch(PoolRedisKeys.DISCOVER_INVERTED_INDEX, redisScores, true);
        log.info("[pool-migration] 旧版倒排迁移完成: count={}", migrated);
        return migrated;
    }
}
