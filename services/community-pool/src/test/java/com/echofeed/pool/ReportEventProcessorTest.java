package com.echofeed.pool;

import com.echofeed.pool.config.PoolDynamicConfigService;
import com.echofeed.pool.config.PoolProperties;
import com.echofeed.pool.entity.PostStatsBatchItem;
import com.echofeed.pool.entity.PostStatsDelta;
import com.echofeed.pool.manager.ForwardIndexCacheManager;
import com.echofeed.pool.manager.ForwardIndexCacheManager.HashFieldEntry;
import com.echofeed.pool.manager.ForwardIndexCacheManager.HashIncrEntry;
import com.echofeed.pool.manager.PoolScenePolicyManager;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.UserBehaviorCacheManager;
import com.echofeed.pool.manager.UserBehaviorCacheManager.BrowseDurationWriteEntry;
import com.echofeed.pool.mapper.PostMapper;
import com.echofeed.pool.mapper.PostScenePinMapper;
import com.echofeed.pool.mapper.PostStatisticsMapper;
import com.echofeed.pool.mapper.PostTagRelationMapper;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.TrackEvent;
import com.echofeed.pool.service.ReportEventProcessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.mock.env.MockEnvironment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证 {@code community.track.events} 强类型埋点批聚合、XML 分块防外键毒丸统计、
 * Redis 去重与回滚、单次 Pipeline 批量浏览时长写入及静默窗拦截。
 */
@ExtendWith(MockitoExtension.class)
class ReportEventProcessorTest {

    @Mock
    private ForwardIndexCacheManager forwardIndexCacheManager;
    @Mock
    private UserBehaviorCacheManager userBehaviorCacheManager;
    @Mock
    private PostMapper postMapper;
    @Mock
    private PostTagRelationMapper tagRelationMapper;
    @Mock
    private PostStatisticsMapper statisticsMapper;
    @Mock
    private PostScenePinMapper scenePinMapper;

    private ObjectMapper objectMapper;
    private MockEnvironment dccEnvironment;
    private PoolDynamicConfigService dccService;
    private PostMetadataLoader postMetadataLoader;
    private ReportEventProcessor processor;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        dccEnvironment = new MockEnvironment();
        dccService = PoolDynamicConfigService.fromEnvironment(dccEnvironment);
        PoolScenePolicyManager policyManager = new PoolScenePolicyManager(dccService, new PoolProperties());
        postMetadataLoader = new PostMetadataLoader(
                postMapper, tagRelationMapper, statisticsMapper, scenePinMapper, (org.springframework.core.task.AsyncTaskExecutor) null);
        processor = new ReportEventProcessor(
                forwardIndexCacheManager,
                userBehaviorCacheManager,
                postMetadataLoader,
                policyManager,
                new PoolMetrics(new SimpleMeterRegistry())
        );
    }

    @Test
    void statsBatchPreparationMustSortPostIdsFilterNonPositiveAndChunkBy500() {
        Map<Long, PostStatsDelta> deltas = new LinkedHashMap<>();
        PostStatsDelta d0 = new PostStatsDelta();
        d0.addPageView(5);
        deltas.put(0L, d0);

        PostStatsDelta d200 = new PostStatsDelta();
        d200.addValidView(2);
        d200.addFinishRead(1);
        deltas.put(200L, d200);

        PostStatsDelta d100 = new PostStatsDelta();
        d100.addExposure(3);
        d100.addPageView(4);
        deltas.put(100L, d100);

        List<PostStatsBatchItem> sorted = PostMetadataLoader.prepareSortedStatsBatchItems(deltas);
        assertThat(sorted).containsExactly(
                new PostStatsBatchItem(100L, 0L, 0L, 3L, 4L),
                new PostStatsBatchItem(200L, 2L, 1L, 0L, 0L)
        );

        // 验证超过 500 条时自动分块调用 XML 批写，杜绝触发 PG 65535 参数上限
        Map<Long, PostStatsDelta> large = new LinkedHashMap<>();
        for (long id = 1; id <= 505; id++) {
            PostStatsDelta d = new PostStatsDelta();
            d.addExposure(1);
            large.put(id, d);
        }
        postMetadataLoader.incrementPostStatistics(large);
        verify(statisticsMapper, times(2)).incrementCountersBatch(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldAggregateDedupWritePgAndGuardFlushRedisInSinglePipeline() throws Exception {
        when(forwardIndexCacheManager.isAvailable()).thenReturn(true);
        when(userBehaviorCacheManager.isAvailable()).thenReturn(true);
        when(userBehaviorCacheManager.batchHSetNx(any())).thenReturn(List.of(true, false, true));
        // 仅 post 101 正排基线存活，post 102 已删不写正排计数（Set<Long> 零 Map<Long, Boolean>）
        when(forwardIndexCacheManager.batchExistingPostIds(any(), eq("status"))).thenReturn(Set.of(101L));

        List<TrackEvent> events = parseEvents(List.of(
                """
                {"event":"community_post_exposure","scene":"discover","user_id":"888","properties":{"post_id":"101"}}
                """,
                """
                {"event":"community_post_exposure","scene":"discover","user_id":"888","properties":{"post_id":"101"}}
                """,
                """
                {"event":"community_post_click","scene":"discover","user_id":"888","properties":{"post_id":"101"}}
                """,
                """
                {"event":"community_post_view","scene":"discover","user_id":"888","properties":{"post_id":"101"}}
                """,
                """
                {"event":"community_post_view","scene":"discover","user_id":"888","properties":{"post_id":"101"}}
                """,
                """
                {"event":"community_post_finish_read","scene":"discover","user_id":"888","properties":{"post_id":"102"}}
                """,
                """
                {"event":"community_page_view","scene":"discover","properties":{"post_id":0}}
                """,
                """
                {"event":"community_post_stay","scene":"featured","user_id":"888","properties":{"duration_sec":45}}
                """
        ));

        processor.processEvents(events);

        // 1. 校验 PG XML 分块批量自增：101 exposure=2, valid_view=1；102 finish_read=1
        ArgumentCaptor<List<PostStatsBatchItem>> pgCaptor = ArgumentCaptor.forClass(List.class);
        verify(statisticsMapper).incrementCountersBatch(pgCaptor.capture());
        assertThat(pgCaptor.getValue()).containsExactly(
                new PostStatsBatchItem(101L, 1L, 0L, 2L, 0L),
                new PostStatsBatchItem(102L, 0L, 1L, 0L, 0L)
        );

        // 2. 校验守卫式回写 Redis
        ArgumentCaptor<List<HashIncrEntry>> incrCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<HashFieldEntry>> setCaptor = ArgumentCaptor.forClass(List.class);
        verify(forwardIndexCacheManager).flushReportStats(incrCaptor.capture(), setCaptor.capture());

        assertThat(incrCaptor.getValue())
                .contains(
                        new HashIncrEntry("community:post:101", "valid_view_uv", 1L),
                        new HashIncrEntry("community:post:101", "exposure_count", 2L),
                        new HashIncrEntry("community:post:0", "page_view_count:discover", 1L),
                        new HashIncrEntry("community:post:0", "page_view_count", 1L),
                        new HashIncrEntry("community:post:exposure:888", "101", 2L)
                )
                .noneMatch(e -> "community:post:102".equals(e.key()));

        assertThat(setCaptor.getValue())
                .containsExactly(new HashFieldEntry("community:post:click:888", "101", "1"));

        // 3. featured 场景停留时长通过单次 Pipeline 批量写入
        ArgumentCaptor<List<BrowseDurationWriteEntry>> browseCaptor = ArgumentCaptor.forClass(List.class);
        verify(userBehaviorCacheManager).batchIncrBrowseDurationAndTs(browseCaptor.capture());
        assertThat(browseCaptor.getValue()).hasSize(1);
        assertThat(browseCaptor.getValue().get(0).seconds()).isEqualTo(45L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void pgFailureMustRollbackDedupMarkersAndThrow() throws Exception {
        when(userBehaviorCacheManager.isAvailable()).thenReturn(true);
        when(userBehaviorCacheManager.batchHSetNx(any())).thenReturn(List.of(true));
        doThrow(new RuntimeException("pg down")).when(statisticsMapper).incrementCountersBatch(any());

        List<TrackEvent> events = parseEvents(List.of("""
                {"event":"community_post_view","scene":"discover","user_id":"777","properties":{"post_id":"300"}}
                """));

        assertThatThrownBy(() -> processor.processEvents(events))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("increment counters failed");

        ArgumentCaptor<List<HashFieldEntry>> rollbackCaptor = ArgumentCaptor.forClass(List.class);
        verify(userBehaviorCacheManager).batchHDel(rollbackCaptor.capture());
        assertThat(rollbackCaptor.getValue())
                .containsExactly(new HashFieldEntry("community:post:view:777", "300", "1"));
        verify(forwardIndexCacheManager, never()).flushReportStats(any(), any());
    }

    @Test
    void stayEventInSilentControlWindowMustBeDropped() throws Exception {
        dccEnvironment.setProperty("echofeed.dcc.pool.channel_control.enabled", "true");
        dccEnvironment.setProperty("echofeed.dcc.pool.channel_control.channels.featured.controlTimeStart", "0");
        dccEnvironment.setProperty("echofeed.dcc.pool.channel_control.channels.featured.controlTimeEnd", "1440");
        dccService.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("echofeed.dcc.pool.channel_control.enabled")));

        List<TrackEvent> events = parseEvents(List.of("""
                {"event":"community_post_stay","scene":"featured","user_id":"888","properties":{"duration_sec":60}}
                """));
        processor.processEvents(events);

        verify(userBehaviorCacheManager, never()).batchIncrBrowseDurationAndTs(any());
    }

    private List<TrackEvent> parseEvents(List<String> payloads) throws Exception {
        List<TrackEvent> list = new ArrayList<>(payloads.size());
        for (String json : payloads) {
            list.add(objectMapper.readValue(json, TrackEvent.class));
        }
        return list;
    }
}
