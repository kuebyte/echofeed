package com.echofeed.pool.mq.handler;

import com.echofeed.pool.config.ConditionalOnPoolRole;
import com.echofeed.pool.config.ConditionalOnPoolRole.PoolRole;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Kafka 帖子事件批内规划器：负责合法性校验、状态归一化、同帖事件塌缩与受众迁移保序重放规划。
 * <p>
 * <ul>
 *     <li>同帖普通生命周期事件采用 last-event-wins 塌缩；</li>
 *     <li>含 {@code audience_exchange} 的帖子保留整段到达顺序逐条重放；</li>
 *     <li>轻量事件（{@code like/unlike} 与 {@code pin/unpin}）按类别各保留最后一条，
 *     并在同批最终动作是 {@code delete} 时熔断跳过防止复活已删帖。</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnPoolRole(PoolRole.EVENT_CONSUMER)
public class PostEventBatchPlanner {

    /**
     * 对一批强类型帖子变更事件执行批内规划。
     */
    public PlannedPostBatch plan(List<PostChangeEvent> events, PoolMetrics metrics) {
        PlannedPostBatch planned = new PlannedPostBatch();
        if (events == null || events.isEmpty()) {
            return planned;
        }
        Map<Long, List<PostChangeEvent>> seqByPostId = new LinkedHashMap<>();

        for (PostChangeEvent evt : events) {
            if (evt == null || evt.postIdValue() <= 0L) {
                if (metrics != null) {
                    metrics.recordPostEventDrop("invalid_post_id", evt != null ? evt.getEventType() : "unknown");
                }
                log.warn("[pool-event] 忽略非法 post_id 消息: postId={}, eventType={}",
                        evt != null ? evt.getPostId() : null, evt != null ? evt.getEventType() : null);
                continue;
            }
            if (evt.getEventType() == null || !PoolConstants.KNOWN_POST_EVENTS.contains(evt.getEventType())) {
                if (metrics != null) {
                    metrics.recordPostEventDrop("unknown_event_type", evt.getEventType());
                }
                log.warn("[pool-event] 忽略未知事件类型: postId={}, eventType={}", evt.postIdValue(), evt.getEventType());
                continue;
            }

            normalizeEventStatus(evt);
            long pid = evt.postIdValue();
            if (PoolConstants.isLightweightPostEvent(evt.getEventType())) {
                LightweightPair pair = planned.lightweight.computeIfAbsent(pid, k -> new LightweightPair());
                if (PoolConstants.POST_EVENT_LIKE.equals(evt.getEventType())
                        || PoolConstants.POST_EVENT_UNLIKE.equals(evt.getEventType())) {
                    pair.like = evt;
                } else {
                    pair.pin = evt;
                }
            } else {
                seqByPostId.computeIfAbsent(pid, k -> new ArrayList<>()).add(evt);
            }
        }

        for (Map.Entry<Long, List<PostChangeEvent>> entry : seqByPostId.entrySet()) {
            List<PostChangeEvent> list = entry.getValue();
            boolean hasAudienceExchange = list.stream()
                    .anyMatch(e -> PoolConstants.POST_EVENT_AUDIENCE_EXCHANGE.equals(e.getEventType()));
            if (hasAudienceExchange) {
                planned.ordered.put(entry.getKey(), list);
            } else {
                planned.lifecycle.put(entry.getKey(), list.get(list.size() - 1));
            }
        }

        planned.uniquePostIds.addAll(planned.lifecycle.keySet());
        planned.uniquePostIds.addAll(planned.ordered.keySet());
        planned.uniquePostIds.addAll(planned.lightweight.keySet());
        return planned;
    }

    /**
     * 收集本批需要预加载主发现流四表元数据的帖子 ID 列表。
     */
    public List<Long> collectDiscoverBatchPostIds(PlannedPostBatch planned) {
        List<Long> ids = new ArrayList<>();
        for (PostChangeEvent evt : planned.lifecycle.values()) {
            if (eventTargetsDiscover(evt) || evt.getTargetAudience() == null || evt.getTargetAudience().isEmpty()) {
                ids.add(evt.postIdValue());
            }
        }
        for (List<PostChangeEvent> seq : planned.ordered.values()) {
            for (PostChangeEvent evt : seq) {
                if (eventTargetsDiscover(evt) || evt.getTargetAudience() == null || evt.getTargetAudience().isEmpty()) {
                    ids.add(evt.postIdValue());
                }
            }
        }
        return ids;
    }

    /**
     * 判断事件（含受众迁移的新旧受众）是否涉及主发现流频道。
     */
    public static boolean eventTargetsDiscover(PostChangeEvent evt) {
        List<Integer> combined = new ArrayList<>();
        if (evt.getTargetAudience() != null) {
            combined.addAll(evt.getTargetAudience());
        }
        if (PoolConstants.POST_EVENT_AUDIENCE_EXCHANGE.equals(evt.getEventType())
                && evt.getOldTargetAudience() != null) {
            combined.addAll(evt.getOldTargetAudience());
        }
        return PoolConstants.expandTargetAudiences(combined).contains(PoolConstants.TARGET_AUDIENCE_DISCOVER);
    }

    private static void normalizeEventStatus(PostChangeEvent evt) {
        if (PoolConstants.POST_EVENT_PUBLISH.equals(evt.getEventType())) {
            evt.setStatus(PoolConstants.POST_STATUS_PUBLISHED);
        } else if (PoolConstants.POST_EVENT_UNPUBLISH.equals(evt.getEventType())) {
            evt.setStatus(PoolConstants.POST_STATUS_UNPUBLISHED);
        }
    }

    /**
     * 批内事件规划结果。
     */
    public static class PlannedPostBatch {
        public final Map<Long, PostChangeEvent> lifecycle = new LinkedHashMap<>();
        public final Map<Long, List<PostChangeEvent>> ordered = new LinkedHashMap<>();
        public final Map<Long, LightweightPair> lightweight = new LinkedHashMap<>();
        public final Set<Long> uniquePostIds = new LinkedHashSet<>();

        public PostChangeEvent terminalLifecycle(long pid) {
            List<PostChangeEvent> seq = ordered.get(pid);
            if (seq != null && !seq.isEmpty()) {
                return seq.get(seq.size() - 1);
            }
            return lifecycle.get(pid);
        }
    }

    /**
     * 同帖批内轻量事件槽位（点赞与置顶互不覆盖，各保留最后一条）。
     */
    public static class LightweightPair {
        public PostChangeEvent like;
        public PostChangeEvent pin;

        public List<PostChangeEvent> ordered() {
            List<PostChangeEvent> list = new ArrayList<>(2);
            if (like != null) {
                list.add(like);
            }
            if (pin != null) {
                list.add(pin);
            }
            return list;
        }
    }
}
