package com.echofeed.pool;

import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.CommunityInvertedIndexEntity;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.entity.PostStatisticsEntity;
import com.echofeed.pool.entity.PostTagJoinRow;
import com.echofeed.pool.manager.ForwardIndexCacheManager;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.manager.PostHashMapper;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.mapper.CommunityInvertedIndexMapper;
import com.echofeed.pool.mapper.LiteRankMapper;
import com.echofeed.pool.mapper.PostMapper;
import com.echofeed.pool.mapper.PostScenePinMapper;
import com.echofeed.pool.mapper.PostStatisticsMapper;
import com.echofeed.pool.mapper.PostTagRelationMapper;
import com.echofeed.pool.metrics.PoolMetrics;
import com.echofeed.pool.mq.dto.PostChangeEvent;
import com.echofeed.pool.mq.handler.PostDeleteEventHandler;
import com.echofeed.pool.mq.handler.PostEventBatchPlanner;
import com.echofeed.pool.mq.handler.PostEventHandler;
import com.echofeed.pool.mq.handler.PostIndexPersistenceService;
import com.echofeed.pool.mq.handler.PostPinAndLikeEventHandler;
import com.echofeed.pool.mq.handler.PostPublishEventHandler;
import com.echofeed.pool.mq.handler.PostRedisIndexSyncSupport;
import com.echofeed.pool.mq.handler.PostUnpublishEventHandler;
import com.echofeed.pool.mq.handler.PostUpdateEventHandler;
import com.echofeed.pool.service.PostEventProcessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证 5 大帖子变更策略处理器（发布/下架/更新与受众迁移/删除/置顶点赞）、{@link Transactional} PG 先行落库后写 Redis、
 * 零 {@code Thread.sleep}、SQLSTATE 23503 外键跳过与同批删除防复活机制。
 */
@ExtendWith(MockitoExtension.class)
class PostEventProcessorTest {

    @Mock
    private InvertedIndexCacheManager invertedIndexCacheManager;
    @Mock
    private ForwardIndexCacheManager forwardIndexCacheManager;
    @Mock
    private CommunityInvertedIndexMapper invertedIndexMapper;
    @Mock
    private LiteRankMapper liteRankMapper;
    @Mock
    private PostMapper postMapper;
    @Mock
    private PostStatisticsMapper statisticsMapper;
    @Mock
    private PostTagRelationMapper tagRelationMapper;
    @Mock
    private PostScenePinMapper scenePinMapper;

    private ObjectMapper objectMapper;
    private PostEventProcessor processor;

    @BeforeAll
    static void initMyBatisPlusCache() {
        MyBatisPlusTestSupport.initEntityLambdaCache(PostScenePinEntity.class);
    }

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        PoolMetrics metrics = new PoolMetrics(new SimpleMeterRegistry());
        PostMetadataLoader metadataLoader = new PostMetadataLoader(
                postMapper, tagRelationMapper, statisticsMapper, scenePinMapper, (org.springframework.core.task.AsyncTaskExecutor) null);
        PostHashMapper hashMapper = new PostHashMapper(objectMapper);
        PostIndexPersistenceService persistenceService = new PostIndexPersistenceService(invertedIndexMapper, liteRankMapper);
        PostRedisIndexSyncSupport syncSupport = new PostRedisIndexSyncSupport(
                persistenceService, invertedIndexCacheManager, invertedIndexMapper, metadataLoader, hashMapper, metrics);

        List<PostEventHandler> handlers = List.of(
                new PostPublishEventHandler(syncSupport, metrics),
                new PostUnpublishEventHandler(syncSupport, metrics),
                new PostUpdateEventHandler(syncSupport, persistenceService, invertedIndexCacheManager, metadataLoader, metrics),
                new PostDeleteEventHandler(syncSupport, metadataLoader, metrics),
                new PostPinAndLikeEventHandler(persistenceService, forwardIndexCacheManager)
        );
        processor = new PostEventProcessor(new PostEventBatchPlanner(), metadataLoader, handlers, metrics);
    }

    @Test
    @SuppressWarnings("unchecked")
    void discoverPublishShouldSyncPgBeforeRedisRebuildMissingBaselineAndWriteFullHash() throws Exception {
        PostEntity post = new PostEntity();
        post.setId(1001L);
        post.setPostId(1001L);
        post.setTitle("实战复盘");
        post.setSummary("高并发调优");
        post.setStatus(PoolConstants.POST_STATUS_PUBLISHED);
        post.setIsDeleted(false);
        post.setPostType(PoolConstants.POST_TYPE_IMAGE_TEXT);
        post.setCoverType(PoolConstants.COVER_TYPE_IMAGE);
        post.setCoverImageUrl("http://img/1001.jpg");
        post.setTargetAudience(List.of(1));
        post.setSourceAuthor("创作者A");
        post.setSourceSpace("系统架构圈");
        post.setPublishedAt(1750000100L);
        post.setUpdatedAt(1750000100L);
        post.setRealLikeCount(7);
        post.setBaseLikeCount(2);

        PostTagJoinRow tagRow = new PostTagJoinRow();
        tagRow.setPostId(1001L);
        tagRow.setTagId(10L);
        tagRow.setName("实战复盘");

        PostStatisticsEntity stat = new PostStatisticsEntity();
        stat.setPostId(1001L);
        stat.setValidViewCount(42L);
        stat.setFinishReadCount(30L);
        stat.setExposureCount(100L);

        when(postMapper.findByIdsDirect(List.of(1001L))).thenReturn(List.of(post));
        when(tagRelationMapper.findTagsByPostIds(List.of(1001L))).thenReturn(List.of(tagRow));
        when(statisticsMapper.findByPostIds(List.of(1001L))).thenReturn(List.of(stat));
        when(scenePinMapper.selectList(any())).thenReturn(List.of());
        when(invertedIndexCacheManager.isAvailable()).thenReturn(true);
        when(invertedIndexCacheManager.exists(PoolRedisKeys.DISCOVER_INVERTED_INDEX)).thenReturn(false);

        CommunityInvertedIndexEntity hist = new CommunityInvertedIndexEntity();
        hist.setPostId(900L);
        hist.setPublishTime(LocalDateTime.of(2026, 1, 1, 12, 0));
        when(invertedIndexMapper.findByIndexNamePageAfter(PoolRedisKeys.DISCOVER_INVERTED_INDEX, 0L, 1024))
                .thenReturn(List.of(hist));

        PostChangeEvent evt = parseEvent("""
                {"event_type":"publish","post_id":"1001","status":1,"target_audience":[1],"published_at":1750000100}
                """);
        processor.processEvents(List.of(evt));

        // 校验 PG 落库严格发生在 Redis 索引写入之前
        InOrder order = inOrder(invertedIndexMapper, invertedIndexCacheManager);
        order.verify(invertedIndexMapper).upsert(eq("discover"), eq(PoolRedisKeys.DISCOVER_INVERTED_INDEX), eq(1001L), any());
        order.verify(invertedIndexCacheManager).zAddBatch(eq(PoolRedisKeys.DISCOVER_INVERTED_INDEX), any(), eq(false));

        ArgumentCaptor<Map<String, String>> hashCaptor = ArgumentCaptor.forClass(Map.class);
        order.verify(invertedIndexCacheManager).syncDiscoverPost(
                eq(PoolRedisKeys.DISCOVER_INVERTED_INDEX),
                eq("community:post:1001"),
                eq("1001"),
                eq(1750000100.0),
                hashCaptor.capture(),
                eq(true),
                eq(true)
        );
        Map<String, String> written = hashCaptor.getValue();
        assertThat(written).containsEntry("space_name", "系统架构圈");
        assertThat(written).containsEntry("author_name", "创作者A");
        assertThat(written).containsEntry("status", "online");
        assertThat(written).containsEntry("valid_view_uv", "42");
        assertThat(written).containsEntry("complete_read_uv", "30");
    }

    @Test
    void unpublishStrategyShouldSyncFeaturedOfflineInTxBeforeRedis() throws Exception {
        when(invertedIndexCacheManager.isAvailable()).thenReturn(true);

        PostChangeEvent evt = parseEvent("""
                {"event_type":"unpublish","post_id":4010,"target_audience":[2],"published_at":1750000300,"real_like_count":6}
                """);
        processor.processEvents(List.of(evt));

        InOrder order = inOrder(invertedIndexMapper, liteRankMapper, invertedIndexCacheManager);
        order.verify(invertedIndexMapper).deleteByPostId(PoolRedisKeys.FEATURED_INVERTED_INDEX, 4010L);
        order.verify(liteRankMapper).upsertForward(4010L, 1750000300L, 6, (short) 2, false);
        order.verify(liteRankMapper).upsertReverse(PoolRedisKeys.FEATURED_INVERTED_INDEX, 4010L, 1750000300L, (short) 1);
        order.verify(invertedIndexCacheManager).syncFeaturedPost(
                eq(PoolRedisKeys.FEATURED_INVERTED_INDEX),
                eq("community:post:4010"),
                eq("4010"),
                eq(1750000300.0),
                eq(false),
                eq(Map.of("status", "offline"))
        );
    }

    @Test
    void audienceExchangeStrategyShouldRemoveOnlyFeaturedReverseWithoutDeletingSharedHash() throws Exception {
        PostEntity post = new PostEntity();
        post.setId(6001L);
        post.setPostId(6001L);
        post.setTitle("仅保留发现流");
        post.setStatus(PoolConstants.POST_STATUS_PUBLISHED);
        post.setIsDeleted(false);
        post.setPostType(PoolConstants.POST_TYPE_IMAGE_TEXT);
        post.setCoverType(PoolConstants.COVER_TYPE_IMAGE);
        post.setTargetAudience(List.of(1));
        post.setPublishedAt(1750000500L);
        post.setUpdatedAt(1750000500L);

        when(postMapper.findByIdsDirect(List.of(6001L))).thenReturn(List.of(post));
        when(tagRelationMapper.findTagsByPostIds(List.of(6001L))).thenReturn(List.of());
        when(statisticsMapper.findByPostIds(List.of(6001L))).thenReturn(List.of());
        when(scenePinMapper.selectList(any())).thenReturn(List.of());
        when(invertedIndexCacheManager.isAvailable()).thenReturn(true);
        when(invertedIndexCacheManager.exists(PoolRedisKeys.DISCOVER_INVERTED_INDEX)).thenReturn(true);

        PostChangeEvent evt = parseEvent("""
                {"event_type":"audience_exchange","post_id":6001,"status":1,"old_target_audience":[1,2],"target_audience":[1],"published_at":1750000500}
                """);
        processor.processEvents(List.of(evt));

        verify(invertedIndexMapper).deleteByPostId(PoolRedisKeys.FEATURED_INVERTED_INDEX, 6001L);
        verify(liteRankMapper).deleteReverse(PoolRedisKeys.FEATURED_INVERTED_INDEX, 6001L);
        verify(invertedIndexCacheManager).zRem(PoolRedisKeys.FEATURED_INVERTED_INDEX, "6001");
        verify(invertedIndexCacheManager, never()).deletePostIndex(anyString(), anyString(), anyString());
    }

    @Test
    void deleteInSameBatchMustPreventLightweightLikeResurrectionWithoutThreadSleep() throws Exception {
        when(invertedIndexCacheManager.isAvailable()).thenReturn(true);
        when(postMapper.findByIdsDirect(List.of(2002L))).thenReturn(List.of());

        PostChangeEvent deleteEvt = parseEvent("""
                {"event_type":"delete","post_id":2002,"target_audience":[1]}
                """);
        PostChangeEvent likeEvt = parseEvent("""
                {"event_type":"like","post_id":2002,"real_like_count":99}
                """);

        long startMs = System.currentTimeMillis();
        processor.processEvents(List.of(likeEvt, deleteEvt));
        long elapsedMs = System.currentTimeMillis() - startMs;

        // 零 Thread.sleep，缺失帖子立即完成单次复查且耗时远小于原 1400ms 休眠
        assertThat(elapsedMs).isLessThan(500L);
        verify(invertedIndexMapper).deleteByPostId(PoolRedisKeys.DISCOVER_INVERTED_INDEX, 2002L);
        verify(invertedIndexCacheManager).deletePostIndex(PoolRedisKeys.DISCOVER_INVERTED_INDEX, "community:post:2002", "2002");
        verify(forwardIndexCacheManager, never()).hSet(anyString(), anyString(), anyString());
    }

    @Test
    void featuredForeignKeyViolationShouldDetectSqlState23503AndSkipSafely() throws Exception {
        SQLException sqlEx = new SQLException("insert or update violates foreign key constraint", "23503");
        doThrow(new RuntimeException("pg fk error", sqlEx))
                .when(invertedIndexMapper)
                .upsert(eq("featured"), eq(PoolRedisKeys.FEATURED_INVERTED_INDEX), eq(3003L), any());

        PostChangeEvent evt = parseEvent("""
                {"event_type":"publish","post_id":3003,"status":1,"target_audience":[2],"published_at":1750000200}
                """);
        processor.processEvents(List.of(evt));

        verify(invertedIndexCacheManager, never())
                .syncFeaturedPost(anyString(), anyString(), anyString(), anyDouble(), anyBoolean(), any());
    }

    @Test
    void featuredPublishShouldSyncPgLiteTablesAndRedisInOrder() throws Exception {
        when(invertedIndexCacheManager.isAvailable()).thenReturn(true);

        PostChangeEvent evt = parseEvent("""
                {"event_type":"publish","post_id":4004,"status":1,"target_audience":[2],"published_at":1750000300,"updated_at":1750000310}
                """);
        processor.processEvents(List.of(evt));

        InOrder order = inOrder(invertedIndexMapper, liteRankMapper, invertedIndexCacheManager);
        order.verify(invertedIndexMapper).upsert(eq("featured"), eq(PoolRedisKeys.FEATURED_INVERTED_INDEX), eq(4004L), any());
        order.verify(liteRankMapper).upsertForward(4004L, 1750000300L, 0, (short) 1, true);
        order.verify(liteRankMapper).upsertReverse(PoolRedisKeys.FEATURED_INVERTED_INDEX, 4004L, 1750000300L, (short) 0);
        order.verify(invertedIndexCacheManager).syncFeaturedPost(
                eq(PoolRedisKeys.FEATURED_INVERTED_INDEX),
                eq("community:post:4004"),
                eq("4004"),
                eq(1750000300.0),
                eq(true),
                any()
        );
    }

    @Test
    void lightweightPinAndLikeEventsShouldUpdateRedisHashAndFailureShouldBlockOffset() throws Exception {
        when(forwardIndexCacheManager.isAvailable()).thenReturn(true);
        long futureExpire = System.currentTimeMillis() / 1000L + 7200L;

        PostChangeEvent likeEvt = parseEvent("""
                {"event_type":"like","post_id":5005,"real_like_count":18}
                """);
        PostChangeEvent pinEvt = parseEvent(String.format(
                "{\"event_type\":\"pin\",\"post_id\":5005,\"is_pinned\":true,\"pin_expire_at\":%d}", futureExpire));

        processor.processEvents(List.of(likeEvt, pinEvt));

        verify(liteRankMapper).updateForwardLikeCount(5005L, 18);
        verify(forwardIndexCacheManager).hSet("community:post:5005", "real_like_count", "18");
        verify(forwardIndexCacheManager).hSetFields(eq("community:post:5005"), eq(Map.of(
                "is_pinned", "1",
                "pinned_expire_at", Long.toString(futureExpire)
        )));

        doThrow(new RuntimeException("redis timeout"))
                .when(forwardIndexCacheManager).hSet(anyString(), anyString(), anyString());
        assertThatThrownBy(() -> processor.processEvents(List.of(likeEvt)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("offset not committed");
    }

    @Test
    void pgPersistenceServiceMultiTableWriteMethodsMustDeclareTransactional() throws Exception {
        List<String> txMethods = List.of(
                "syncDiscoverInverted",
                "syncFeaturedPublished",
                "syncFeaturedOffline",
                "deleteFeaturedAll",
                "removeFeaturedReverseOnly"
        );
        for (String name : txMethods) {
            Method found = null;
            for (Method m : PostIndexPersistenceService.class.getDeclaredMethods()) {
                if (m.getName().equals(name)) {
                    found = m;
                    break;
                }
            }
            assertThat(found).as("方法 %s 必须存在", name).isNotNull();
            assertThat(found.getAnnotation(Transactional.class))
                    .as("PG 写方法 %s 必须标注 @Transactional", name)
                    .isNotNull();
        }
    }

    private PostChangeEvent parseEvent(String json) throws Exception {
        return objectMapper.readValue(json, PostChangeEvent.class);
    }
}
