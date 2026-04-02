package com.echofeed.pool;

import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.FeedRankRequestDTO;
import com.echofeed.api.pool.dto.FeedRankResponseDTO;
import com.echofeed.pool.config.PoolDynamicConfig;
import com.echofeed.pool.config.PoolDynamicConfigService;
import com.echofeed.pool.config.PoolProperties;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.converter.PoolFeedConverterImpl;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.entity.PostStatisticsEntity;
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
import com.echofeed.pool.service.FeedRankService;
import com.echofeed.pool.service.FeedRankingEngine;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * 验证 Session 分页去重（跨页 0 重复）、MapStruct 转换与 Redis 异常直查 PG 降级链路。
 */
@ExtendWith(MockitoExtension.class)
class FeedRankServiceTest {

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

    private PostHashMapper postHashMapper;
    private FeedRankService rankService;

    @BeforeAll
    static void initMyBatisPlusCache() {
        MyBatisPlusTestSupport.initEntityLambdaCache(PostScenePinEntity.class);
    }

    @BeforeEach
    void setUp() {
        PoolProperties props = new PoolProperties();
        PoolDynamicConfigService dcc = PoolDynamicConfigService.inMemory(PoolDynamicConfig.defaults());
        PoolScenePolicyManager policyManager = new PoolScenePolicyManager(dcc, props);
        PostMetadataLoader metadataLoader = new PostMetadataLoader(
                postMapper, tagRelationMapper, statisticsMapper, scenePinMapper, (org.springframework.core.task.AsyncTaskExecutor) null);
        postHashMapper = new PostHashMapper(new ObjectMapper());
        PoolMetrics metrics = new PoolMetrics(new SimpleMeterRegistry());

        FeedQueryService queryService = new FeedQueryService(
                invertedIndexCacheManager,
                forwardIndexCacheManager,
                userBehaviorCacheManager,
                invertedIndexMapper,
                postMapper,
                metadataLoader,
                policyManager,
                postHashMapper,
                metrics
        );
        rankService = new FeedRankService(
                queryService,
                new FeedRankingEngine(),
                invertedIndexCacheManager,
                userBehaviorCacheManager,
                postMapper,
                metadataLoader,
                policyManager,
                postHashMapper,
                new PoolFeedConverterImpl(),
                metrics
        );
    }

    @Test
    void shouldDeduplicateAcrossPagesUsingRedisSessionHash() {
        long now = Instant.now().getEpochSecond();
        when(invertedIndexCacheManager.isAvailable()).thenReturn(true);
        when(forwardIndexCacheManager.isAvailable()).thenReturn(true);
        when(userBehaviorCacheManager.isAvailable()).thenReturn(true);
        when(scenePinMapper.selectList(any())).thenReturn(List.of());
        when(invertedIndexCacheManager.zCard(PoolRedisKeys.DISCOVER_INVERTED_INDEX)).thenReturn(4L);
        when(invertedIndexCacheManager.zRevRange(PoolRedisKeys.DISCOVER_INVERTED_INDEX, 200))
                .thenReturn(List.of("104", "103", "102", "101"));

        List<Map<String, String>> hashes = List.of(
                completeDiscoverHash(104L, now - 100),
                completeDiscoverHash(103L, now - 200),
                completeDiscoverHash(102L, now - 300),
                completeDiscoverHash(101L, now - 400)
        );
        when(forwardIndexCacheManager.batchGetHashFields(any(), any())).thenReturn(hashes);

        Set<Long> sessionStore = new LinkedHashSet<>();
        doAnswer(inv -> {
            sessionStore.clear();
            return null;
        }).when(userBehaviorCacheManager).clearSessionExposed("sess-1");
        when(userBehaviorCacheManager.readSessionExposed("sess-1")).thenAnswer(inv -> new LinkedHashSet<>(sessionStore));
        doAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(1);
            sessionStore.addAll(ids);
            return null;
        }).when(userBehaviorCacheManager).recordSessionExposed(eq("sess-1"), any(), any());

        FeedRankRequestDTO p0Req = FeedRankRequestDTO.builder()
                .scene("discover")
                .sessionId("sess-1")
                .pageIndex(0)
                .pageSize(2)
                .debug(true)
                .build();

        FeedRankResponseDTO page0 = rankService.rankFeed(p0Req);
        assertThat(page0.isDegraded()).isFalse();
        assertThat(page0.isHasMore()).isTrue();
        assertThat(page0.getList()).extracting(item -> item.getId()).containsExactly(104L, 103L);
        assertThat(page0.getDebugInfo()).hasSize(2);

        FeedRankRequestDTO p1Req = FeedRankRequestDTO.builder()
                .scene("discover")
                .sessionId("sess-1")
                .pageIndex(1)
                .pageSize(2)
                .build();

        FeedRankResponseDTO page1 = rankService.rankFeed(p1Req);
        assertThat(page1.isDegraded()).isFalse();
        assertThat(page1.isHasMore()).isFalse();
        assertThat(page1.getList()).extracting(item -> item.getId()).containsExactly(102L, 101L);
    }

    @Test
    void shouldFallbackDirectlyToPgPostsStatsAndScenePinsWhenRedisFails() {
        long now = Instant.now().getEpochSecond();
        when(invertedIndexCacheManager.isAvailable()).thenReturn(true);
        when(invertedIndexCacheManager.zCard(anyString())).thenThrow(new RuntimeException("Redis connection refused"));

        PostEntity p201 = onlinePost(201L, now - 72 * 3600, "老帖置顶");
        PostEntity p202 = onlinePost(202L, now - 600, "最新帖");
        PostEntity p203 = onlinePost(203L, now - 1200, "次新帖");

        PostScenePinEntity pin201 = new PostScenePinEntity();
        pin201.setScene("discover");
        pin201.setPostRecordId(201L);
        pin201.setPinType(PoolConstants.PIN_TYPE_QUALITY);
        pin201.setPinnedAt(now - 60);
        pin201.setExpireAt(now + 3600);

        PostStatisticsEntity stat201 = new PostStatisticsEntity();
        stat201.setPostId(201L);
        stat201.setValidViewCount(88L);
        stat201.setFinishReadCount(66L);

        when(scenePinMapper.selectList(any())).thenReturn(List.of(pin201));
        when(postMapper.findOnlineByAudience(eq(PoolConstants.TARGET_AUDIENCE_DISCOVER), anyInt()))
                .thenReturn(List.of(p202, p203, p201));
        when(statisticsMapper.findByPostIds(any())).thenReturn(List.of(stat201));
        when(tagRelationMapper.findTagsByPostIds(any())).thenReturn(List.of());

        FeedRankRequestDTO req = FeedRankRequestDTO.builder()
                .scene("discover")
                .userId(9001L)
                .sessionId("sess-degraded")
                .pageIndex(0)
                .pageSize(10)
                .debug(true)
                .build();

        FeedRankResponseDTO resp = rankService.rankFeed(req);
        assertThat(resp.isDegraded()).isTrue();
        assertThat(resp.getList()).hasSize(3);
        assertThat(resp.getList().get(0).getId()).isEqualTo(201L);
        assertThat(resp.getList().get(0).isPinned()).isTrue();
        assertThat(resp.getList().get(0).getValidViewCount()).isEqualTo(88L);
        assertThat(resp.getDebugInfo().get(0).getPinBonus()).isEqualTo(200);
        assertThat(resp.getList().get(1).getId()).isEqualTo(202L);
        assertThat(resp.getList().get(2).getId()).isEqualTo(203L);
    }

    private static PostEntity onlinePost(long id, long publishTime, String title) {
        PostEntity p = new PostEntity();
        p.setId(id);
        p.setPostId(id);
        p.setTitle(title);
        p.setSummary("摘要");
        p.setStatus(PoolConstants.POST_STATUS_PUBLISHED);
        p.setIsDeleted(false);
        p.setPostType(PoolConstants.POST_TYPE_IMAGE_TEXT);
        p.setCoverType(PoolConstants.COVER_TYPE_IMAGE);
        p.setCoverImageUrl("http://127.0.0.1:9000/community-media/a.jpg");
        p.setTargetAudience(List.of(1));
        p.setSourceAuthor("创作者");
        p.setSourceSpace("公共广场");
        p.setPublishedAt(publishTime);
        p.setCreatedAt(publishTime);
        p.setUpdatedAt(publishTime);
        p.setRealLikeCount(5);
        p.setBaseLikeCount(0);
        return p;
    }

    private Map<String, String> completeDiscoverHash(long id, long publishTime) {
        DiscoverForwardIndexItemDTO item = DiscoverForwardIndexItemDTO.builder()
                .postId(id)
                .status(PoolRedisKeys.HASH_STATUS_ONLINE)
                .publishTime(publishTime)
                .updatedAt(publishTime)
                .postType(1)
                .coverType(1)
                .cover("http://img/" + id)
                .coverUrl("http://img/" + id)
                .title("post-" + id)
                .summary("summary")
                .tags("[]")
                .authorName("author")
                .spaceName("public-square")
                .targetAudience(List.of(1))
                .isPinned("0")
                .build();
        return postHashMapper.toDiscoverFieldMap(item);
    }
}
