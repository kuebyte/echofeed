package com.echofeed.pool.mq.handler;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.manager.ForwardIndexCacheManager;
import com.echofeed.pool.manager.PostHashMapper;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 策略处理器 5：帖子置顶与点赞轻量变更事件（{@code pin} / {@code unpin} / {@code like} / {@code unlike}）。
 * <p>
 * 仅刷新正排 Hash 局部字段及轻量正排点赞计数，避免触发整帖全量回源重建。
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
@RequiredArgsConstructor
public class PostPinAndLikeEventHandler implements PostEventHandler {

    private static final Set<String> SUPPORTED = Set.of(
            PoolConstants.POST_EVENT_PIN,
            PoolConstants.POST_EVENT_UNPIN,
            PoolConstants.POST_EVENT_LIKE,
            PoolConstants.POST_EVENT_UNLIKE
    );

    private final PostIndexPersistenceService persistenceService;
    private final ForwardIndexCacheManager forwardIndexCacheManager;

    @Override
    public Set<String> supportedEventTypes() {
        return SUPPORTED;
    }

    @Override
    public void handle(PostChangeEvent evt, PostEventContext context) {
        long postId = evt.postIdValue();
        String hashKey = PoolRedisKeys.postHashKey(postId);
        try {
            if (PoolConstants.POST_EVENT_LIKE.equals(evt.getEventType())
                    || PoolConstants.POST_EVENT_UNLIKE.equals(evt.getEventType())) {
                // 先更新 PG 轻量正排表（若记录不存在忽略非致命异常），再刷新 Redis 正排点赞字段
                try {
                    persistenceService.updateFeaturedLikeCount(postId, evt.getRealLikeCount());
                } catch (Exception ex) {
                    log.debug("[pool-event] 同步轻量正排表点赞数忽略异常: postId={}, err={}", postId, ex.getMessage());
                }
                if (forwardIndexCacheManager != null && forwardIndexCacheManager.isAvailable()) {
                    forwardIndexCacheManager.hSet(
                            hashKey,
                            PoolRedisKeys.FIELD_REAL_LIKE_COUNT,
                            Integer.toString(evt.getRealLikeCount())
                    );
                }
            } else if (PoolConstants.POST_EVENT_PIN.equals(evt.getEventType())
                    || PoolConstants.POST_EVENT_UNPIN.equals(evt.getEventType())) {
                if (forwardIndexCacheManager == null || !forwardIndexCacheManager.isAvailable()) {
                    return;
                }
                long now = Instant.now().getEpochSecond();
                boolean effectivePinned = evt.isPinnedValue();
                String pinExpireVal = "0";
                if (evt.getPinExpireAt() != null && evt.getPinExpireAt() > 0L) {
                    if (evt.getPinExpireAt() <= now) {
                        effectivePinned = false;
                    } else {
                        pinExpireVal = Long.toString(evt.getPinExpireAt());
                    }
                }
                Map<String, String> fields = new LinkedHashMap<>(2);
                fields.put(PoolRedisKeys.FIELD_IS_PINNED, PostHashMapper.boolToStr(effectivePinned));
                fields.put(PoolRedisKeys.FIELD_PIN_EXPIRE_AT, pinExpireVal);
                forwardIndexCacheManager.hSetFields(hashKey, fields);
            }
        } catch (Exception ex) {
            context.markRedisFailed();
            log.error("[pool-event] 轻量事件更新失败: postId={}, eventType={}, err={}",
                    postId, evt.getEventType(), ex.getMessage());
        }
    }
}
