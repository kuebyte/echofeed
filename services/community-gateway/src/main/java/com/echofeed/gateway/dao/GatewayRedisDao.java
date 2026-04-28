package com.echofeed.gateway.dao;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.constant.GatewayRedisKeyConstants;
import com.echofeed.gateway.enums.GatewayErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.BatchOptions;
import org.redisson.api.RBatch;
import org.redisson.api.RBucket;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 网关 Redis 数据访问层（统一基于 Redisson 与 {@link StringCodec#INSTANCE} 存取字符串键值）。
 */
@Slf4j
@Repository
public class GatewayRedisDao {

    private static final String SESSION_START_FIELD = "_session_start";
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final RedissonClient redissonClient;
    private final Clock clock;

    @Autowired
    public GatewayRedisDao(
            ObjectProvider<RedissonClient> redissonClientProvider,
            ObjectProvider<Clock> clockProvider
    ) {
        this(
                redissonClientProvider != null ? redissonClientProvider.getIfAvailable() : null,
                clockProvider != null ? clockProvider.getIfAvailable(() -> Clock.system(CommunityConstants.DEFAULT_ZONE))
                        : Clock.system(CommunityConstants.DEFAULT_ZONE)
        );
    }

    public GatewayRedisDao(RedissonClient redissonClient, Clock clock) {
        this.redissonClient = redissonClient;
        this.clock = clock != null ? clock : Clock.system(CommunityConstants.DEFAULT_ZONE);
    }

    /**
     * 读取当前会话已曝光帖子 ID 集合（HKEYS {@code community:feed:session:{session_id}}）。
     */
    public Set<Long> readSessionExposed(String sessionId) {
        if (redissonClient == null || sessionId == null || sessionId.isBlank()) {
            return Collections.emptySet();
        }
        String key = GatewayRedisKeyConstants.KEY_PREFIX_SESSION + sessionId;
        try {
            RMap<String, String> map = redissonClient.getMap(key, StringCodec.INSTANCE);
            Set<String> fields = map.readAllKeySet();
            if (fields == null || fields.isEmpty()) {
                return Collections.emptySet();
            }
            Set<Long> out = new HashSet<>(fields.size());
            int skipped = 0;
            for (String field : fields) {
                try {
                    out.add(Long.parseLong(field));
                } catch (NumberFormatException ignored) {
                    skipped++;
                }
            }
            if (skipped > 0) {
                log.debug("redis session 跳过非数字字段 session={} skipped={}", sessionId, skipped);
            }
            return out;
        } catch (Exception ex) {
            log.warn("读取会话曝光集合失败 session={} err={}", sessionId, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.REDIS_UNAVAILABLE, "redis unavailable: " + ex.getMessage(), "redis_unavailable", ex);
        }
    }

    /**
     * 写入会话已下发帖子曝光记录并按需刷新空闲 TTL（写入 {@code community:feed:session:*}）。
     */
    public void writeSessionExposure(String sessionId, Collection<Long> postIds, boolean refreshTtl, Duration ttl) {
        if (redissonClient == null || sessionId == null || sessionId.isBlank()) {
            return;
        }
        String key = GatewayRedisKeyConstants.KEY_PREFIX_SESSION + sessionId;
        Duration effectiveTtl = (ttl != null && !ttl.isNegative() && !ttl.isZero()) ? ttl : Duration.ofMinutes(35);
        try {
            if (postIds == null || postIds.isEmpty()) {
                if (refreshTtl) {
                    redissonClient.getMap(key, StringCodec.INSTANCE).expire(effectiveTtl);
                }
                return;
            }
            String nowText = Long.toString(Instant.now(clock).getEpochSecond());
            Map<String, String> entries = new LinkedHashMap<>(postIds.size());
            for (Long id : postIds) {
                if (id != null && id > 0L) {
                    entries.put(Long.toString(id), nowText);
                }
            }
            if (entries.isEmpty()) {
                return;
            }
            RBatch batch = redissonClient.createBatch(BatchOptions.defaults());
            batch.<String, String>getMap(key, StringCodec.INSTANCE).fastPutIfAbsentAsync(SESSION_START_FIELD, nowText);
            batch.<String, String>getMap(key, StringCodec.INSTANCE).putAllAsync(entries);
            if (refreshTtl) {
                batch.<String, String>getMap(key, StringCodec.INSTANCE).expireAsync(effectiveTtl);
            }
            batch.execute();
        } catch (Exception ex) {
            log.warn("写入会话曝光记录失败 session={} err={}", sessionId, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.REDIS_UNAVAILABLE, "redis unavailable: " + ex.getMessage(), "redis_unavailable", ex);
        }
    }

    /**
     * 读取用户原始曝光计数（用于 debug=true 观测输出，读 HGETALL {@code community:post:exposure:{uid}}）。
     */
    public Map<Long, Integer> readUserPostExposures(long uid) {
        if (redissonClient == null || uid <= 0L) {
            return Collections.emptyMap();
        }
        String key = GatewayRedisKeyConstants.KEY_PREFIX_POST_EXPOSURE + uid;
        try {
            Map<String, String> fields = redissonClient.<String, String>getMap(key, StringCodec.INSTANCE).readAllMap();
            if (fields == null || fields.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<Long, Integer> out = new HashMap<>(fields.size());
            for (Map.Entry<String, String> entry : fields.entrySet()) {
                try {
                    long postId = Long.parseLong(entry.getKey());
                    int count = Integer.parseInt(entry.getValue());
                    out.put(postId, count);
                } catch (NumberFormatException ignored) {
                    // 忽略脏字段
                }
            }
            return out;
        } catch (Exception ex) {
            log.warn("读取用户曝光计数失败 uid={} err={}", uid, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.REDIS_UNAVAILABLE, "redis unavailable: " + ex.getMessage(), "redis_unavailable", ex);
        }
    }

    /**
     * 读取用户点击社区入口的时间戳（HGET {@code community:user:{uid}:community_clicked {menu}}）。
     */
    public long getCommunityClicked(long uid, String menu) {
        if (redissonClient == null || uid <= 0L || menu == null || menu.isBlank()) {
            return 0L;
        }
        String key = GatewayRedisKeyConstants.KEY_PREFIX_USER + uid + GatewayRedisKeyConstants.KEY_SUFFIX_COMMUNITY_CLICK;
        try {
            String val = redissonClient.<String, String>getMap(key, StringCodec.INSTANCE).get(menu);
            if (val == null || val.isBlank()) {
                return 0L;
            }
            return Long.parseLong(val.trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        } catch (Exception ex) {
            log.warn("读取社区入口点击记录失败 uid={} menu={} err={}", uid, menu, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.REDIS_UNAVAILABLE, "redis unavailable: " + ex.getMessage(), "redis_unavailable", ex);
        }
    }

    /**
     * 写入用户点击社区入口时间戳并刷新 TTL（写入 {@code community:user:{uid}:community_clicked}）。
     */
    public void recordCommunityClick(long uid, String menu, Duration ttl) {
        if (redissonClient == null || uid <= 0L || menu == null || menu.isBlank()) {
            return;
        }
        String key = GatewayRedisKeyConstants.KEY_PREFIX_USER + uid + GatewayRedisKeyConstants.KEY_SUFFIX_COMMUNITY_CLICK;
        Duration effectiveTtl = (ttl != null && !ttl.isNegative() && !ttl.isZero()) ? ttl : Duration.ofDays(30);
        try {
            String nowText = Long.toString(Instant.now(clock).getEpochSecond());
            RBatch batch = redissonClient.createBatch(BatchOptions.defaults());
            batch.<String, String>getMap(key, StringCodec.INSTANCE).fastPutAsync(menu, nowText);
            batch.<String, String>getMap(key, StringCodec.INSTANCE).expireAsync(effectiveTtl);
            batch.execute();
        } catch (Exception ex) {
            log.warn("写入社区入口点击记录失败 uid={} menu={} err={}", uid, menu, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.REDIS_UNAVAILABLE, "redis unavailable: " + ex.getMessage(), "redis_unavailable", ex);
        }
    }

    /**
     * 读取指定频道当日累计浏览时长（秒）：GET {@code community:browse_duration:{scene}:{uid}:{yyyyMMdd}}。
     */
    public int getUserBrowseDurationForScene(String scene, long userId) {
        if (redissonClient == null || userId <= 0L) {
            return 0;
        }
        String key = buildBrowseDurationKey(scene, userId);
        try {
            RBucket<String> bucket = redissonClient.getBucket(key, StringCodec.INSTANCE);
            String val = bucket.get();
            if (val == null || val.isBlank()) {
                return 0;
            }
            try {
                return Integer.parseInt(val.trim());
            } catch (NumberFormatException ex) {
                throw new BusinessException(GatewayErrorCode.REDIS_UNAVAILABLE,
                        "invalid duration value " + val + " for user " + userId, "redis_unavailable", ex);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(GatewayErrorCode.REDIS_UNAVAILABLE,
                    "redis unavailable: " + ex.getMessage(), "redis_unavailable", ex);
        }
    }

    /**
     * 读取指定频道当日浏览时长最后更新时间戳（Unix 秒）：GET {@code community:browse_duration_ts:{scene}:{uid}:{yyyyMMdd}}。
     */
    public long getUserBrowseDurationUpdatedAtForScene(String scene, long userId) {
        if (redissonClient == null || userId <= 0L) {
            return 0L;
        }
        String key = buildBrowseDurationTsKey(scene, userId);
        try {
            RBucket<String> bucket = redissonClient.getBucket(key, StringCodec.INSTANCE);
            String val = bucket.get();
            if (val == null || val.isBlank()) {
                return 0L;
            }
            try {
                return Long.parseLong(val.trim());
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        } catch (Exception ex) {
            throw new BusinessException(GatewayErrorCode.REDIS_UNAVAILABLE,
                    "redis unavailable: " + ex.getMessage(), "redis_unavailable", ex);
        }
    }

    public String buildBrowseDurationKey(String scene, long userId) {
        String sc = (scene != null && !scene.isBlank()) ? scene.trim() : CommunityConstants.SCENE_FEATURED;
        return GatewayRedisKeyConstants.KEY_PREFIX_BROWSE_DURATION + sc + ":" + userId + ":"
                + LocalDate.now(clock).format(DATE_FORMATTER);
    }

    public String buildBrowseDurationTsKey(String scene, long userId) {
        String sc = (scene != null && !scene.isBlank()) ? scene.trim() : CommunityConstants.SCENE_FEATURED;
        return GatewayRedisKeyConstants.KEY_PREFIX_BROWSE_DURATION_TS + sc + ":" + userId + ":"
                + LocalDate.now(clock).format(DATE_FORMATTER);
    }
}
