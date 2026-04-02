package com.echofeed.pool;

import com.echofeed.api.pool.dto.BrowseDurationResultDTO;
import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.ExposureItemDTO;
import com.echofeed.api.pool.dto.FeaturedForwardIndexItemDTO;
import com.echofeed.pool.config.PoolDynamicConfigService;
import com.echofeed.pool.config.PoolProperties;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.CommunityInvertedIndexEntity;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.manager.ForwardIndexCacheManager;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.manager.PoolScenePolicyManager;
import com.echofeed.pool.manager.PostHashMapper;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.manager.UserBehaviorCacheManager;
import com.echofeed.pool.mapper.CommunityInvertedIndexMapper;
import com.echofeed.pool.mapper.PostMapper;
import com.echofeed.pool.mapper.PostScenePinMapper;
import com.echofeed.pool.mapper.PostStatisticsMapper;
import com.echofeed.pool.mapper.PostTagRelationMapper;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.service.FeedQueryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.mock.env.MockEnvironment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证 {@link FeedQueryService} 倒排召回、强类型双正排批查、PG 回源修补与 Redis 故障降级行为。
 */
@ExtendWith(MockitoExtension.class)
class FeedQueryServiceTest {

    @Mock
    private InvertedIndexCacheManager invertedIndexCacheManager;
    @Mock
    private ForwardIndexCacheManager forwardIndexCacheManager;
    @Mock
    private UserBehaviorCacheManager userBehaviorCacheManager;
    @Mock
    private CommunityInvertedIndexMapper invertedIndexMapper;
    @Mock
    private PostMapper postMapper;
    @Mock
    private PostStatisticsMapper statisticsMapper;
    @Mock
    private PostTagRelationMapper tagRelationMapper;
    @Mock
    private PostScenePinMapper scenePinMapper;

    private MockEnvironment dccEnvironment;
    private PoolDynamicConfigService dccService;
    private FeedQueryService service;

    @BeforeAll
    static void initMyBatisPlusCache() {
        MyBatisPlusTestSupport.initEntityLambdaCache(PostScenePinEntity.class);
    }

    @BeforeEach
    void setUp() {
        dccEnvironment = new MockEnvironment();
        dccService = PoolDynamicConfigService.fromEnvironment(dccEnvironment);
        PoolScenePolicyManager policyManager = new PoolScenePolicyManager(dccService, new PoolProperties());
        PostMetadataLoader metadataLoader = new PostMetadataLoader(
                postMapper, tagRelationMapper, statisticsMapper, scenePinMapper, (org.springframework.core.task.AsyncTaskExecutor) null);
        PostHashMapper hashMapper = new PostHashMapper(new ObjectMapper());
        service = new FeedQueryService(
                invertedIndexCacheManager,
                forwardIndexCacheManager,
                userBehaviorCacheManager,
                invertedIndexMapper,
                postMapper,
                metadataLoader,
                policyManager,
                hashMapper,
                new PoolMetrics(new SimpleMeterRegistry())
        );
    }

    @Test
    void queryInvertedIndexShouldFallbackToPgWhenRedisThrowsOrEmpty() {
        when(invertedIndexCacheManager.isAvailable()).thenReturn(true);
        when(invertedIndexCacheManager.zCard(PoolRedisKeys.DISCOVER_INVERTED_INDEX))
                .thenThrow(new RuntimeException("redis down"));

        CommunityInvertedIndexEntity r1 = new CommunityInvertedIndexEntity();
        r1.setPostId(301L);
        CommunityInvertedIndexEntity r2 = new CommunityInvertedIndexEntity();
        r2.setPostId(302L);
        when(invertedIndexMapper.findByIndexName(PoolRedisKeys.DISCOVER_INVERTED_INDEX, 10))
                .thenReturn(List.of(r1, r2));

        FeedQueryService.InvertedQueryResult res = service.queryInvertedIndex(PoolRedisKeys.DISCOVER_INVERTED_INDEX, 10);
        assertThat(res.fromPostgres()).isTrue();
        assertThat(res.postIds()).containsExactly(301L, 302L);
        assertThat(res.total()).isEqualTo(2L);
    }

    @Test
    void batchQueryForwardDiscoverShouldBackfillAndRepairIncompleteSnapshot() {
        when(forwardIndexCacheManager.isAvailable()).thenReturn(true);
        when(forwardIndexCacheManager.batchGetHashFields(any(), any()))
                .thenReturn(List.of(Map.of("status", "online", "publish_time", "1700000000")));

        PostEntity post = new PostEntity();
        post.setId(501L);
        post.setPostId(501L);
        post.setTitle("回源修复帖");
        post.setStatus(PoolConstants.POST_STATUS_PUBLISHED);
        post.setIsDeleted(false);
        post.setPostType(PoolConstants.POST_TYPE_IMAGE_TEXT);
        post.setCoverType(PoolConstants.COVER_TYPE_IMAGE);
        post.setCoverImageUrl("http://img/501.jpg");
        post.setTargetAudience(List.of(1));
        post.setSourceSpace("技术圈");
        post.setPublishedAt(1700000000L);
        post.setUpdatedAt(1700000100L);

        when(postMapper.findByIdsDirect(List.of(501L))).thenReturn(List.of(post));
        when(tagRelationMapper.findTagsByPostIds(List.of(501L))).thenReturn(List.of());
        when(statisticsMapper.findByPostIds(List.of(501L))).thenReturn(List.of());
        when(scenePinMapper.selectList(any())).thenReturn(List.of());

        List<DiscoverForwardIndexItemDTO> items = service.batchQueryDiscoverForwardIndex(List.of(501L));
        assertThat(items).hasSize(1);
        DiscoverForwardIndexItemDTO item = items.get(0);
        assertThat(item.getTitle()).isEqualTo("回源修复帖");
        assertThat(item.getSpaceName()).isEqualTo("技术圈");
        verify(forwardIndexCacheManager).batchRepairDiscoverSnapshots(any());
    }

    @Test
    void batchQueryForwardFeaturedShouldPreserveNullOnMissing() {
        when(forwardIndexCacheManager.isAvailable()).thenReturn(true);
        when(forwardIndexCacheManager.batchGetHashFields(any(), any())).thenReturn(List.of(
                Map.of("publish_time", "1700000001", "real_like_count", "12", "status", "online", "updated_at", "1700000099"),
                Map.of()
        ));

        List<FeaturedForwardIndexItemDTO> items = service.batchQueryFeaturedForwardIndex(List.of(101L, 999L));
        assertThat(items).hasSize(2);
        FeaturedForwardIndexItemDTO hit = items.get(0);
        assertThat(hit.getPostId()).isEqualTo(101L);
        assertThat(hit.getLikeCount()).isEqualTo(12L);
        assertThat(hit.getPostStatus()).isEqualTo(1);
        assertThat(hit.getUpdatedAt()).isEqualTo(1700000099L);
        assertThat(items.get(1)).isNull();
    }

    @Test
    void queryExposureShouldTruncateBeyond200Posts() {
        List<Long> ids = new ArrayList<>();
        for (long i = 1; i <= 205; i++) {
            ids.add(i);
        }
        when(userBehaviorCacheManager.getHashFields(eq(PoolRedisKeys.exposureKey(888L)), any()))
                .thenReturn(Map.of("1", "3", "200", "4"));

        List<ExposureItemDTO> items = service.queryExposure(888L, ids);
        assertThat(items).hasSize(205);
        assertThat(items.get(0).getExposureCount()).isEqualTo(3L);
        assertThat(items.get(199).getExposureCount()).isEqualTo(4L);
        assertThat(items.get(204).getExposureCount()).isEqualTo(0L);
    }

    @Test
    void validateBrowseDurationShouldFailOpenOnRedisErrorAndRespectDynamicThreshold() {
        when(userBehaviorCacheManager.isAvailable()).thenReturn(true);
        when(userBehaviorCacheManager.getString(anyString())).thenThrow(new RuntimeException("timeout"));

        BrowseDurationResultDTO failOpen = service.validateBrowseDurationForScene("featured", 888L);
        assertThat(failOpen.isAllowed()).isTrue();
        assertThat(failOpen.getRemainingSeconds()).isEqualTo(1800L);

        dccEnvironment.setProperty("echofeed.dcc.pool.community.durationLockThreshold", "600");
        dccService.onEnvironmentChange(new EnvironmentChangeEvent(Set.of("echofeed.dcc.pool.community.durationLockThreshold")));
        doReturn("650").when(userBehaviorCacheManager).getString(anyString());

        BrowseDurationResultDTO limited = service.validateBrowseDurationForScene("featured", 888L);
        assertThat(limited.isAllowed()).isFalse();
        assertThat(limited.getRemainingSeconds()).isZero();
        assertThat(limited.getAccumulatedSeconds()).isEqualTo(650L);
    }

    @Test
    void queryClickedShouldParseNumericHashKeys() {
        when(userBehaviorCacheManager.getHashKeys(PoolRedisKeys.clickKey(888L))).thenReturn(Set.of("101", "202", "bad"));
        List<Long> clicked = service.queryClicked(888L);
        assertThat(clicked).containsExactlyInAnyOrder(101L, 202L);
    }
}
