package com.echofeed.gateway.service;

import io.github.kuebyte.base.security.context.ContextPropagatingTaskDecorator;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.context.UserContextHolder;
import com.echofeed.gateway.config.DynamicGatewayConfig;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.config.GatewayProperties;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.converter.FeedCardConverter;
import com.echofeed.gateway.converter.FeedCardConverterImpl;
import com.echofeed.gateway.dao.GatewayRedisDao;
import com.echofeed.gateway.manager.FeedCardAssembler;
import com.echofeed.gateway.manager.FeedRankingManager;
import com.echofeed.gateway.manager.FeedRecallManager;
import com.echofeed.gateway.manager.PoolDownstreamManager;
import com.echofeed.gateway.manager.PostDownstreamManager;
import com.echofeed.gateway.metrics.GatewayMetrics;
import com.echofeed.gateway.model.ActiveScenePin;
import com.echofeed.gateway.model.FeedPage;
import com.echofeed.gateway.model.FeedQueryRequest;
import com.echofeed.gateway.model.PostProjection;
import com.echofeed.gateway.vo.PostAuthorVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.MDC;
import org.springframework.core.task.SimpleAsyncTaskExecutor;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Feed 编排主链路单元测试（替代原 {@code FeedOrchestrationServiceTest}）：
 * 验证 Spring 托管虚拟线程执行器 + {@link ContextPropagatingTaskDecorator} 上下文传播、
 * Caffeine 召回缓存、{@code Set<Long>} 曝光过滤、强置顶插队与 pool 故障降级兜底。
 */
class FeedServiceTest {

    private final FeedCardConverter converter = new FeedCardConverterImpl();

    @AfterEach
    void cleanupContext() {
        UserContextHolder.clear();
        MDC.clear();
    }

    private SimpleAsyncTaskExecutor createManagedVirtualExecutor() {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("test-vt-");
        executor.setVirtualThreads(true);
        executor.setTaskDecorator(new ContextPropagatingTaskDecorator());
        return executor;
    }

    @Test
    void discoverFeedOrchestratesStrongPinSetFilterContextPropagationAndCaffeineCache() {
        PoolDownstreamManager poolManager = Mockito.mock(PoolDownstreamManager.class);
        PostDownstreamManager postManager = Mockito.mock(PostDownstreamManager.class);
        GatewayRedisDao redisDao = Mockito.mock(GatewayRedisDao.class);

        when(poolManager.isAvailable()).thenReturn(true);
        when(postManager.isPostClientAvailable()).thenReturn(true);
        when(postManager.isPinClientAvailable()).thenReturn(true);

        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        Clock fixedClock = Clock.fixed(now, CommunityConstants.DEFAULT_ZONE);
        GatewayDynamicConfigService dynamicCfg = GatewayDynamicConfigService.inMemory(DynamicGatewayConfig.defaults());
        GatewayProperties props = new GatewayProperties();
        SimpleAsyncTaskExecutor executor = createManagedVirtualExecutor();

        FeedRankingManager rankingManager = new FeedRankingManager(converter);
        FeedRecallManager recallManager = new FeedRecallManager(
                poolManager, postManager, rankingManager, dynamicCfg, props, executor, fixedClock);
        FeedCardAssembler cardAssembler = new FeedCardAssembler(postManager, converter, dynamicCfg);
        FeedService feedService = new FeedService(
                recallManager, rankingManager, cardAssembler, redisDao, dynamicCfg, props,
                GatewayMetrics.noop(), executor, fixedClock);

        // 绑定主线程 UserContext 与 MDC，验证异步虚拟线程自动收到传播上下文
        UserContext caller = UserContext.builder()
                .userId(42L).spaceId(101L).role("user").token("tok").authenticated(true).build();
        UserContextHolder.set(caller);
        MDC.put("trace_id", "trace-vt-propagation");
        AtomicReference<Long> seenUidInVirtualThread = new AtomicReference<>();
        AtomicReference<String> seenTraceInVirtualThread = new AtomicReference<>();

        when(postManager.getActiveScenePins("discover"))
                .thenReturn(List.of(new ActiveScenePin(999L, CommunityConstants.SCENE_PIN_TYPE_STRONG, 0L, now.plusSeconds(3600).getEpochSecond())));
        when(poolManager.recallInverted("discover", 200)).thenReturn(List.of(101L, 102L, 103L));
        when(redisDao.readSessionExposed("sess-1")).thenReturn(Set.of(101L));

        PostProjection p102 = onlineDiscoverPost(102L, now.minusSeconds(100).getEpochSecond());
        PostProjection p103 = onlineDiscoverPost(103L, now.minusSeconds(200).getEpochSecond());
        PostProjection p999 = onlineDiscoverPost(999L, now.minusSeconds(500).getEpochSecond());

        when(poolManager.batchGetForwardIndex(eq(List.of(102L, 103L)), eq(1)))
                .thenAnswer(inv -> {
                    UserContext ctx = UserContextHolder.get();
                    seenUidInVirtualThread.set(ctx != null ? ctx.getUserId() : null);
                    seenTraceInVirtualThread.set(MDC.get("trace_id"));
                    return List.of(p102, p103);
                });
        when(poolManager.getUserClicked(42L)).thenReturn(Set.of(103L));
        when(poolManager.getUserPostExposure(eq(42L), eq(List.of(102L, 103L)))).thenReturn(Map.of(102L, 1, 103L, 5));

        when(postManager.batchGetPostDetails(eq(List.of(999L)), eq(1), eq(42L))).thenReturn(List.of(p999));
        when(postManager.batchGetPostDetails(eq(List.of(102L, 103L)), eq(1), eq(42L))).thenReturn(List.of(p102, p103));

        FeedPage page = feedService.getFeedPage(new FeedQueryRequest("discover", "sess-1", 0, 2, 1, false), 42L);
        assertThat(page.list()).extracting(c -> c.getId()).containsExactly(999L, 102L);
        assertThat(page.list().get(0).isPinned()).isTrue();
        assertThat(page.list().get(0).getPinType()).isEqualTo(CommunityConstants.SCENE_PIN_TYPE_STRONG);
        assertThat(page.hasMore()).isTrue();

        // 验证 ContextPropagatingTaskDecorator 成功传播 UserContext 与 MDC 至虚拟线程
        assertThat(seenUidInVirtualThread.get()).isEqualTo(42L);
        assertThat(seenTraceInVirtualThread.get()).isEqualTo("trace-vt-propagation");

        // 扁平三路并发确保 getUserClicked(42L) 仅调用一次（无重复调用）
        verify(poolManager, times(1)).getUserClicked(42L);

        // 5 秒内第二次调用命中 Caffeine 召回与置顶本地缓存，不重复穿透下游
        feedService.getFeedPage(new FeedQueryRequest("discover", "sess-1", 0, 2, 1, false), 42L);
        verify(poolManager, times(1)).recallInverted("discover", 200);
        verify(postManager, times(1)).getActiveScenePins("discover");
    }

    @Test
    void guestFeedSkipsUserCallsAndFallsBackToPostServiceWhenPoolFails() {
        PoolDownstreamManager poolManager = Mockito.mock(PoolDownstreamManager.class);
        PostDownstreamManager postManager = Mockito.mock(PostDownstreamManager.class);
        GatewayRedisDao redisDao = Mockito.mock(GatewayRedisDao.class);

        when(poolManager.isAvailable()).thenReturn(true);
        when(postManager.isPostClientAvailable()).thenReturn(true);
        when(postManager.isPinClientAvailable()).thenReturn(false);

        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        Clock fixedClock = Clock.fixed(now, CommunityConstants.DEFAULT_ZONE);
        GatewayDynamicConfigService dynamicCfg = GatewayDynamicConfigService.inMemory(DynamicGatewayConfig.defaults());
        GatewayProperties props = new GatewayProperties();
        SimpleAsyncTaskExecutor executor = createManagedVirtualExecutor();

        FeedRankingManager rankingManager = new FeedRankingManager(converter);
        FeedRecallManager recallManager = new FeedRecallManager(
                poolManager, postManager, rankingManager, dynamicCfg, props, executor, fixedClock);
        FeedCardAssembler cardAssembler = new FeedCardAssembler(postManager, converter, dynamicCfg);
        FeedService feedService = new FeedService(
                recallManager, rankingManager, cardAssembler, redisDao, dynamicCfg, props,
                GatewayMetrics.noop(), executor, fixedClock);

        // pool 倒排与正排均故障，自动降级 community-post /posts/all 与 /posts/batch-detail
        when(poolManager.recallInverted(any(), anyInt())).thenThrow(new RuntimeException("pool timeout"));
        when(postManager.getAllPostIds(200)).thenReturn(List.of(501L));
        when(poolManager.batchGetForwardIndex(any(), anyInt())).thenThrow(new RuntimeException("pool forward down"));

        PostProjection p501 = onlineDiscoverPost(501L, now.minusSeconds(60).getEpochSecond());
        when(postManager.batchGetPostDetails(eq(List.of(501L)), eq(1), eq(null))).thenReturn(List.of(p501));
        when(redisDao.readSessionExposed("guest_1")).thenReturn(Set.of());

        FeedPage page = feedService.getFeedPage(new FeedQueryRequest("discover", "guest_1", 0, 10, 1, false), null);
        assertThat(page.list()).hasSize(1);
        assertThat(page.list().get(0).getId()).isEqualTo(501L);

        // 游客态严格跳过所有用户维度调用
        verify(poolManager, never()).getUserClicked(anyLong());
        verify(poolManager, never()).getUserPostExposure(anyLong(), any());
    }

    private static PostProjection onlineDiscoverPost(long id, long publishTime) {
        PostProjection p = new PostProjection();
        p.setId(id);
        p.setPostId(id);
        p.setTitle("帖子" + id);
        p.setStatus(CommunityConstants.POST_STATUS_ONLINE);
        p.setCoverType(CommunityConstants.COVER_TYPE_IMAGE);
        p.setPostType(CommunityConstants.POST_TYPE_IMAGE);
        p.setPublishTime(publishTime);
        p.setUpdatedAt(publishTime);
        p.setTargetAudience(List.of(CommunityConstants.TARGET_AUDIENCE_DISCOVER));
        p.setAnonymousEnabled(false);
        p.setSelf(false);
        p.setAuthor(new PostAuthorVO("作者" + id, "https://cdn/avatar.png", false));
        return p;
    }
}
