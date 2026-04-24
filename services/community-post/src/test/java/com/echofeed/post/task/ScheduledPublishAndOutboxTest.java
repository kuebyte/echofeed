package com.echofeed.post.task;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.redis.DistributedLockHelper;
import io.github.kuebyte.base.redis.LuaScriptExecutor;
import io.github.kuebyte.base.redis.RedisBatchHelper;
import com.echofeed.post.common.ScoreReconcileHook;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.config.DynamicPostConfigService;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.constant.PostRedisKeys;
import com.echofeed.post.entity.EventOutboxEntity;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostPublishEventOutboxEntity;
import com.echofeed.post.entity.PostPublishTaskEntity;
import com.echofeed.post.entity.PostStatisticsEntity;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.enums.PublishTaskStatus;
import com.echofeed.post.manager.PostCacheManager;
import com.echofeed.post.manager.PostMetricsManager;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.mapper.EventOutboxMapper;
import com.echofeed.post.mapper.PostMapper;
import com.echofeed.post.mapper.PostPublishEventOutboxMapper;
import com.echofeed.post.mapper.PostPublishTaskMapper;
import com.echofeed.post.mq.PostChangeEvent;
import com.echofeed.post.mq.PostEventPublisher;
import com.echofeed.post.service.FeedRebuildService;
import com.echofeed.post.service.OutboxPublishService;
import com.echofeed.post.service.ScheduledPublishService;
import com.echofeed.post.service.TagService;
import com.echofeed.post.vo.feed.FeedRebuildResultVO;
import com.echofeed.post.vo.tag.TagVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBatch;
import org.redisson.api.RLock;
import org.redisson.api.RMapAsync;
import org.redisson.api.RScoredSortedSetAsync;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ClassPathResource;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 定时发布任务、双 Outbox 死信与租约围栏、Feed 外置 Lua 原子重建及点赞 SMISMEMBER 缓存单元测试。
 */
@ExtendWith(MockitoExtension.class)
class ScheduledPublishAndOutboxTest {

    @Mock
    private PostPublishTaskMapper publishTaskMapper;
    @Mock
    private PostPublishEventOutboxMapper publishOutboxMapper;
    @Mock
    private EventOutboxMapper eventOutboxMapper;
    @Mock
    private PostMapper postMapper;
    @Mock
    private PostEventPublisher eventPublisher;
    @Mock
    private PostCacheManager postCacheManager;
    @Mock
    private ObjectProvider<ScoreReconcileHook> scoreHookProvider;
    @Mock
    private ScoreReconcileHook scoreReconcileHook;
    @Mock
    private TagService tagService;
    @Mock
    private PostMetricsManager metricsManager;

    private CommunityPostProperties properties;
    private ScheduledPublishService scheduledService;
    private OutboxPublishService outboxService;

    @BeforeEach
    void setUp() {
        properties = new CommunityPostProperties();
        properties.getScheduledPublish().setOverdueWindow(Duration.ofHours(24));
        lenient().when(scoreHookProvider.getIfAvailable()).thenReturn(scoreReconcileHook);

        scheduledService = new ScheduledPublishService(
                publishTaskMapper,
                publishOutboxMapper,
                postMapper,
                eventPublisher,
                postCacheManager,
                properties,
                scoreHookProvider,
                PostTransactionHelper.noOp()
        );
        outboxService = new OutboxPublishService(
                publishOutboxMapper,
                eventOutboxMapper,
                eventPublisher,
                properties,
                (DistributedLockHelper) null,
                new ObjectMapper()
        );
    }

    @Test
    void scheduledPublishServiceTransitionsDueTaskToPublishedAndWritesOutbox() {
        long now = 1_700_000_000L;
        PostPublishTaskEntity task = new PostPublishTaskEntity();
        task.setId(901L);
        task.setPostId(501L);
        task.setGeneration(1);
        task.setScheduledAt(now - 10);
        task.setAttemptCount(1);
        task.setCreatedBy(1001L);
        task.setRequestId("req-sched-1");

        PostEntity post = new PostEntity();
        post.setId(501L);
        post.setStatus((short) PostStatus.SCHEDULED_PENDING.getCode());
        post.setIsDeleted(false);
        post.setCurrentPublishTaskId(901L);
        post.setCreatedBy(1001L);
        post.setSourceSpaceId(77L);
        post.setTargetAudience(List.of(1));

        when(postMapper.lockById(501L)).thenReturn(post);
        when(postMapper.markScheduledPostPublished(501L, 901L, now, now)).thenReturn(1);
        when(publishTaskMapper.markSucceeded(901L, scheduledService.getLeaseOwner(), now)).thenReturn(1);
        when(eventPublisher.buildEvent(any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(new PostChangeEvent());
        when(eventPublisher.serializeEvent(any())).thenReturn("{\"event_type\":\"publish\",\"post_id\":501}");
        when(eventPublisher.getTopic()).thenReturn("community.post.events");

        ScheduledPublishService.TaskOutcome outcome = scheduledService.processClaimedTask(task, now);
        assertEquals(ScheduledPublishService.TaskOutcome.SUCCEEDED, outcome);
        verify(publishTaskMapper).markSucceeded(901L, scheduledService.getLeaseOwner(), now);
        verify(publishOutboxMapper).insertIgnore(
                eq("scheduled-publish:501:901:1"),
                eq(501L),
                eq("community.post.events"),
                anyString(),
                eq(now)
        );
        verify(postCacheManager).evictPostDetail(501L);
        verify(scoreReconcileHook).onPostPublished(eq(501L), eq(1001L), eq(77L), any());
    }

    @Test
    void scheduledPublishServiceMarksOverdueTaskFailed() {
        long now = 1_700_100_000L;
        PostPublishTaskEntity task = new PostPublishTaskEntity();
        task.setId(902L);
        task.setPostId(502L);
        task.setGeneration(1);
        task.setScheduledAt(now - 90_000L); // 超过 24h 窗口

        PostEntity post = new PostEntity();
        post.setId(502L);
        post.setStatus((short) PostStatus.SCHEDULED_PENDING.getCode());
        post.setIsDeleted(false);
        post.setCurrentPublishTaskId(902L);

        when(postMapper.lockById(502L)).thenReturn(post);
        when(publishTaskMapper.markTerminal(
                eq(902L), eq(scheduledService.getLeaseOwner()), eq((short) PublishTaskStatus.FAILED.getCode()),
                eq(PostConstants.SCHEDULE_FAIL_OVERDUE), anyString(), eq(now)))
                .thenReturn(1);

        ScheduledPublishService.TaskOutcome outcome = scheduledService.processClaimedTask(task, now);
        assertEquals(ScheduledPublishService.TaskOutcome.FAILED, outcome);
        verify(publishTaskMapper).markTerminal(
                eq(902L), eq(scheduledService.getLeaseOwner()), eq((short) PublishTaskStatus.FAILED.getCode()),
                eq(PostConstants.SCHEDULE_FAIL_OVERDUE), anyString(), eq(now));
        verify(postMapper).markScheduledPostFailed(502L, 902L, now);
    }

    @Test
    void scheduledPublishServiceMarksStaleWhenPointerChanged() {
        long now = 1_700_000_000L;
        PostPublishTaskEntity task = new PostPublishTaskEntity();
        task.setId(903L);
        task.setPostId(503L);

        PostEntity post = new PostEntity();
        post.setId(503L);
        post.setStatus((short) PostStatus.PUBLISHED.getCode());
        post.setIsDeleted(false);
        post.setCurrentPublishTaskId(null);

        when(postMapper.lockById(503L)).thenReturn(post);

        ScheduledPublishService.TaskOutcome outcome = scheduledService.processClaimedTask(task, now);
        assertEquals(ScheduledPublishService.TaskOutcome.STALE, outcome);
        verify(publishTaskMapper).markTerminal(
                eq(903L), eq(scheduledService.getLeaseOwner()), eq((short) PublishTaskStatus.STALE.getCode()),
                eq(PostConstants.SCHEDULE_FAIL_INVARIANT), anyString(), eq(now));
    }

    @Test
    void outboxPublishServiceDispatchesBothTablesAndTransitionsExhaustedEventsToDeadLetter() {
        properties.getOutbox().setMaxRetries(3);

        PostPublishEventOutboxEntity pubOk = new PostPublishEventOutboxEntity();
        pubOk.setId(11L);
        pubOk.setPostId(501L);
        pubOk.setTopic("community.post.events");
        pubOk.setPayload("{\"event_type\":\"publish\",\"post_id\":501}");
        pubOk.setAttemptCount(1);

        PostPublishEventOutboxEntity pubRetry = new PostPublishEventOutboxEntity();
        pubRetry.setId(12L);
        pubRetry.setPostId(502L);
        pubRetry.setTopic("community.post.events");
        pubRetry.setPayload("{\"event_type\":\"publish\",\"post_id\":502}");
        pubRetry.setAttemptCount(1);

        PostPublishEventOutboxEntity pubDead = new PostPublishEventOutboxEntity();
        pubDead.setId(13L);
        pubDead.setPostId(503L);
        pubDead.setTopic("community.post.events");
        pubDead.setPayload("{\"event_type\":\"publish\",\"post_id\":503}");
        pubDead.setAttemptCount(3); // 已达到最大重试次数

        EventOutboxEntity fb1 = new EventOutboxEntity();
        fb1.setId(21L);
        fb1.setTopic("community.post.events");
        fb1.setPayload("{\"event_type\":\"create\",\"post_id\":601}");

        when(publishOutboxMapper.claimDueEvents(anyLong(), eq(outboxService.getLeaseOwner()), anyLong(), anyInt(), eq(3)))
                .thenReturn(List.of(pubOk, pubRetry, pubDead));
        when(eventOutboxMapper.findPendingBatch(anyInt())).thenReturn(List.of(fb1));
        when(eventPublisher.sendRawSync("community.post.events", "501", pubOk.getPayload())).thenReturn(true);
        when(eventPublisher.sendRawSync("community.post.events", "502", pubRetry.getPayload())).thenReturn(false);
        when(eventPublisher.sendRawSync("community.post.events", "503", pubDead.getPayload())).thenReturn(false);
        // 补偿发件箱必须按载荷中的 post_id="601" 作为 Kafka 分区 Key，而非 outbox.id="21"
        when(eventPublisher.sendRawSync("community.post.events", "601", fb1.getPayload())).thenReturn(true);

        OutboxPublishService.DispatchReport report = outboxService.runOnce();
        assertEquals(1, report.publishOutboxDelivered());
        assertEquals(1, report.publishOutboxRetried());
        assertEquals(1, report.publishOutboxDeadLettered());
        assertEquals(1, report.fallbackDelivered());
        assertEquals(0, report.fallbackRetried());

        verify(publishOutboxMapper).markDelivered(eq(11L), eq(outboxService.getLeaseOwner()), anyLong());
        verify(publishOutboxMapper).markRetry(
                eq(12L), eq(outboxService.getLeaseOwner()), anyLong(), eq("KAFKA_SEND_FAILED"), anyLong());
        verify(publishOutboxMapper).markDeadLetter(
                eq(13L), eq(outboxService.getLeaseOwner()), eq(PostConstants.OUTBOX_DEAD_LETTER_CODE), anyLong());
        verify(eventOutboxMapper).markSuccess(eq(21L), anyLong());
    }

    @Test
    void feedRebuildForwardHashMatchesExact18FieldContract() {
        FeedRebuildService feedService = new FeedRebuildService(
                postMapper, tagService, metricsManager,
                (DistributedLockHelper) null, (RedisBatchHelper) null, (LuaScriptExecutor) null, (RedissonClient) null,
                properties, new ObjectMapper()
        );
        PostEntity post = new PostEntity();
        post.setId(801L);
        post.setStatus((short) PostStatus.PUBLISHED.getCode());
        post.setIsDeleted(false);
        post.setPublishedAt(1_700_000_123L);
        post.setIsPinned(true);
        post.setPinnedExpireAt(1_700_100_000L);
        post.setIsFeatured(true);
        post.setRealLikeCount(12);
        post.setBaseLikeCount(5);
        post.setCoverUrl("https://cdn.example.com/cover.png");
        post.setTitle("精选技术帖");
        post.setSummary("这是一段摘要");
        post.setSourceAuthor("陈明");
        post.setSourceSpace("架构圈");

        PostStatisticsEntity stats = new PostStatisticsEntity();
        stats.setValidViewCount(100L);
        stats.setFinishReadCount(60L);
        stats.setExposureCount(500L);
        stats.setPageViewCount(120L);

        Map<String, String> hash = feedService.buildPostForwardHash(
                post,
                List.of(new TagVO(1L, "Java", 1L)),
                stats,
                1_700_000_500L
        );

        assertEquals(18, hash.size());
        assertEquals("801", hash.get("post_id"));
        assertEquals("online", hash.get("status"));
        assertEquals("1700000123", hash.get("publish_time"));
        assertEquals("1", hash.get("is_pinned"));
        assertEquals("1", hash.get("is_featured"));
        assertEquals("1700100000", hash.get("pinned_expire_at"));
        assertEquals("100", hash.get("valid_view_uv"));
        assertEquals("60", hash.get("complete_read_uv"));
        assertEquals("12", hash.get("real_like_count"));
        assertEquals("5", hash.get("base_like_count"));
        assertEquals("[\"Java\"]", hash.get("tags"));
        assertEquals("陈明", hash.get("author_name"));
        assertEquals("架构圈", hash.get("space_name"));
        assertEquals("500", hash.get("exposure_count"));
        assertEquals("120", hash.get("page_view_count"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void bug01FeedRebuildUsesExternalLuaRenamePersistAndSkipsLockBusyInTask() throws Exception {
        DistributedLockHelper lockHelper = mock(DistributedLockHelper.class);
        RedisBatchHelper batchHelper = mock(RedisBatchHelper.class);
        LuaScriptExecutor luaScriptExecutor = mock(LuaScriptExecutor.class);
        RedissonClient redisson = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        RBatch rBatch = mock(RBatch.class);
        RScoredSortedSetAsync<String> tmpZsetAsync = mock(RScoredSortedSetAsync.class);
        RMapAsync<String, String> hashAsync = mock(RMapAsync.class);

        when(lockHelper.getLock("community:rebuild:lock:discover")).thenReturn(lock);
        when(lock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(true);

        PostEntity post = new PostEntity();
        post.setId(801L);
        post.setStatus((short) PostStatus.PUBLISHED.getCode());
        post.setIsDeleted(false);
        post.setPublishedAt(1_700_000_123L);
        post.setTitle("倒排重建测试");
        when(postMapper.listPublishedBatchByAudience(eq((short) 1), eq(0L), anyInt())).thenReturn(List.of(post));
        when(tagService.batchGetTagsByPostIds(List.of(801L))).thenReturn(Map.of());
        when(metricsManager.batchGetRawStats(List.of(801L))).thenReturn(Map.of());

        when(rBatch.<String>getScoredSortedSet(anyString(), eq(StringCodec.INSTANCE))).thenReturn(tmpZsetAsync);
        when(rBatch.<String, String>getMap(anyString(), eq(StringCodec.INSTANCE))).thenReturn(hashAsync);
        doAnswer(inv -> {
            Consumer<RBatch> consumer = inv.getArgument(0);
            consumer.accept(rBatch);
            return null;
        }).when(batchHelper).execute(any());

        FeedRebuildService feedService = new FeedRebuildService(
                postMapper, tagService, metricsManager,
                lockHelper, batchHelper, luaScriptExecutor, redisson,
                properties, new ObjectMapper()
        );
        FeedRebuildTask feedTask = new FeedRebuildTask(feedService, properties);

        FeedRebuildResultVO result = feedService.rebuildScene("discover");
        assertEquals(1L, result.getWrittenZsetMembers());

        // 严格校验通过外置 Lua evalSha 原子执行 RENAME + PERSIST
        verify(luaScriptExecutor).evalSha(
                eq("lua/feed_rename_persist.lua"),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.INTEGER),
                anyList()
        );
        String luaText = new String(
                new ClassPathResource("lua/feed_rename_persist.lua").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        assertTrue(luaText.contains("RENAME"));
        assertTrue(luaText.contains("PERSIST"));
        verify(lockHelper).unlockSafely(lock);

        // 定时调度抢锁失败时静默正常跳过（不抛异常、不查库），手动触发仍抛出业务异常
        properties.getFeed().setSchedulerEnabled(true);
        properties.getFeed().setValidScenes(List.of("discover"));
        when(lock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(false);
        feedTask.scheduledRebuildAllScenes();
        verify(postMapper).listPublishedBatchByAudience(eq((short) 1), eq(0L), anyInt());

        assertThrows(BusinessException.class, () -> feedService.rebuildScene("discover"));
    }

    @Test
    void bug15OutboxServiceLocksFallbackOutboxUsesPostIdKeyAndXmlFencesLeaseOwner() throws Exception {
        DistributedLockHelper lockHelper = mock(DistributedLockHelper.class);
        RLock lock = mock(RLock.class);
        when(lockHelper.getLock(PostRedisKeys.FALLBACK_OUTBOX_LOCK_KEY)).thenReturn(lock);
        OutboxPublishService lockedService = new OutboxPublishService(
                publishOutboxMapper, eventOutboxMapper, eventPublisher, properties, lockHelper, new ObjectMapper()
        );

        // 1. 抢锁失败时不得扫描 event_outbox，彻底避免多副本重发
        when(publishOutboxMapper.claimDueEvents(anyLong(), anyString(), anyLong(), anyInt(), anyInt())).thenReturn(List.of());
        when(lock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(false);
        OutboxPublishService.DispatchReport skippedReport = lockedService.runOnce();
        assertEquals(0, skippedReport.fallbackDelivered());
        verify(eventOutboxMapper, never()).findPendingBatch(anyInt());
        verify(lockHelper, never()).unlockSafely(any());

        // 2. 抢锁成功时解析载荷 post_id（兼容数字与字符串）作为 Kafka 分区 Key，并在 finally 释放锁
        when(lock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(true);
        EventOutboxEntity fbNumeric = new EventOutboxEntity();
        fbNumeric.setId(101L);
        fbNumeric.setTopic("community.post.events");
        fbNumeric.setPayload("{\"event_type\":\"update\",\"post_id\":888}");

        EventOutboxEntity fbText = new EventOutboxEntity();
        fbText.setId(102L);
        fbText.setTopic("community.post.events");
        fbText.setPayload("{\"event_type\":\"delete\",\"post_id\":\"999\"}");

        when(eventOutboxMapper.findPendingBatch(anyInt())).thenReturn(List.of(fbNumeric, fbText));
        when(eventPublisher.sendRawSync("community.post.events", "888", fbNumeric.getPayload())).thenReturn(true);
        when(eventPublisher.sendRawSync("community.post.events", "999", fbText.getPayload())).thenReturn(true);

        OutboxPublishService.DispatchReport deliveredReport = lockedService.runOnce();
        assertEquals(2, deliveredReport.fallbackDelivered());
        verify(eventPublisher).sendRawSync("community.post.events", "888", fbNumeric.getPayload());
        verify(eventPublisher).sendRawSync("community.post.events", "999", fbText.getPayload());
        verify(lockHelper).unlockSafely(lock);

        // 3. 校验 Mapper 接口零注解原生 SQL，且 XML 更新语句强制携带 lease_owner 围栏
        assertNoNativeSqlAnnotations(PostPublishEventOutboxMapper.class);
        String outboxXml = new String(
                new ClassPathResource("mapper/post/PostPublishEventOutboxMapper.xml").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        assertTrue(extractSqlBlock(outboxXml, "markDelivered").contains("lease_owner = #{leaseOwner}"));
        assertTrue(extractSqlBlock(outboxXml, "markRetry").contains("lease_owner = #{leaseOwner}"));
        assertTrue(extractSqlBlock(outboxXml, "markDeadLetter").contains("lease_owner = #{leaseOwner}"));
    }

    @Test
    void task7ScheduledPublishServiceFencesLeaseLostAndIsolatesPerTaskFailures() throws Exception {
        // 1. 校验 PostPublishTaskMapper 接口零注解原生 SQL，且 XML 三处状态更新均携带 lease_owner 围栏
        assertNoNativeSqlAnnotations(PostPublishTaskMapper.class);
        String taskXml = new String(
                new ClassPathResource("mapper/post/PostPublishTaskMapper.xml").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        assertTrue(extractSqlBlock(taskXml, "markSucceeded").contains("lease_owner = #{leaseOwner}"));
        assertTrue(extractSqlBlock(taskXml, "markRetrying").contains("lease_owner = #{leaseOwner}"));
        assertTrue(extractSqlBlock(taskXml, "markTerminal").contains("lease_owner = #{leaseOwner}"));

        // 2. 租约丢失（markSucceeded 返回 0）时必须中止提交，不得写入 Outbox 或触发后置副作用
        long now = 1_700_000_000L;
        PostPublishTaskEntity leaseLostTask = new PostPublishTaskEntity();
        leaseLostTask.setId(910L);
        leaseLostTask.setPostId(510L);
        leaseLostTask.setGeneration(1);
        leaseLostTask.setScheduledAt(now - 5);
        PostEntity leaseLostPost = new PostEntity();
        leaseLostPost.setId(510L);
        leaseLostPost.setStatus((short) PostStatus.SCHEDULED_PENDING.getCode());
        leaseLostPost.setIsDeleted(false);
        leaseLostPost.setCurrentPublishTaskId(910L);
        when(postMapper.lockById(510L)).thenReturn(leaseLostPost);
        when(postMapper.markScheduledPostPublished(510L, 910L, now, now)).thenReturn(1);
        when(publishTaskMapper.markSucceeded(910L, scheduledService.getLeaseOwner(), now)).thenReturn(0);

        assertEquals(ScheduledPublishService.TaskOutcome.STALE, scheduledService.processClaimedTask(leaseLostTask, now));
        verify(publishOutboxMapper, never()).insertIgnore(anyString(), eq(510L), anyString(), anyString(), anyLong());

        // 3. 单条任务执行及失败回写双双抛异常时，同批次后续任务仍正常发布不被拖垮
        PostPublishTaskEntity badTask = new PostPublishTaskEntity();
        badTask.setId(911L);
        badTask.setPostId(511L);
        badTask.setGeneration(1);
        badTask.setAttemptCount(1);
        badTask.setScheduledAt(now - 10);

        PostPublishTaskEntity goodTask = new PostPublishTaskEntity();
        goodTask.setId(912L);
        goodTask.setPostId(512L);
        goodTask.setGeneration(1);
        goodTask.setAttemptCount(1);
        goodTask.setScheduledAt(System.currentTimeMillis() / 1000L - 5);
        goodTask.setCreatedBy(1002L);
        goodTask.setRequestId("req-good");

        PostEntity goodPost = new PostEntity();
        goodPost.setId(512L);
        goodPost.setStatus((short) PostStatus.SCHEDULED_PENDING.getCode());
        goodPost.setIsDeleted(false);
        goodPost.setCurrentPublishTaskId(912L);
        goodPost.setCreatedBy(1002L);
        goodPost.setSourceSpaceId(88L);
        goodPost.setTargetAudience(List.of(1));

        when(publishTaskMapper.claimDueTasks(anyLong(), eq(scheduledService.getLeaseOwner()), anyLong(), anyInt()))
                .thenReturn(List.of(badTask, goodTask));
        when(postMapper.lockById(511L)).thenThrow(new RuntimeException("模拟数据库瞬断"));
        when(publishTaskMapper.markRetrying(
                eq(911L), eq(scheduledService.getLeaseOwner()), anyLong(), anyString(), anyString(), anyLong()))
                .thenThrow(new RuntimeException("模拟重试回写失败"));

        when(postMapper.lockById(512L)).thenReturn(goodPost);
        when(postMapper.markScheduledPostPublished(eq(512L), eq(912L), anyLong(), anyLong())).thenReturn(1);
        when(publishTaskMapper.markSucceeded(eq(912L), eq(scheduledService.getLeaseOwner()), anyLong())).thenReturn(1);
        when(eventPublisher.buildEvent(any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(new PostChangeEvent());
        when(eventPublisher.serializeEvent(any())).thenReturn("{\"event_type\":\"publish\",\"post_id\":512}");
        when(eventPublisher.getTopic()).thenReturn("community.post.events");

        ScheduledPublishService.RunReport report = scheduledService.runOnce();
        assertEquals(2, report.claimed());
        assertEquals(1, report.retried());
        assertEquals(1, report.succeeded());
        verify(publishOutboxMapper).insertIgnore(
                eq("scheduled-publish:512:912:1"), eq(512L), eq("community.post.events"), anyString(), anyLong());
    }

    @Test
    void postCacheManagerUsesExternalSmismemberLuaForBatchLikeCheck() throws Exception {
        LuaScriptExecutor luaScriptExecutor = mock(LuaScriptExecutor.class);
        PostCacheManager cacheManager = new PostCacheManager(
                null,
                luaScriptExecutor,
                null,
                new DynamicPostConfigService(properties),
                new ObjectMapper()
        );
        when(luaScriptExecutor.evalSha(
                eq("lua/user_like_batch_check.lua"),
                eq(RScript.Mode.READ_WRITE),
                eq(RScript.ReturnType.MULTI),
                eq(List.of("community:user:like:1001")),
                eq("86400"), eq("10"), eq("20"), eq("30")
        )).thenReturn(List.of(1L, 1L, 0L, 1L));

        Set<Long> liked = cacheManager.batchGetLikedPostIdsIfCached(1001L, List.of(10L, 20L, 30L));
        assertEquals(Set.of(10L, 30L), liked);

        String luaText = new String(
                new ClassPathResource("lua/user_like_batch_check.lua").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        assertTrue(luaText.contains("SMISMEMBER"));
    }

    private static void assertNoNativeSqlAnnotations(Class<?> mapperClass) {
        for (Method m : mapperClass.getDeclaredMethods()) {
            assertFalse(m.isAnnotationPresent(Select.class), mapperClass.getSimpleName() + "." + m.getName() + " 不应存在 @Select");
            assertFalse(m.isAnnotationPresent(Insert.class), mapperClass.getSimpleName() + "." + m.getName() + " 不应存在 @Insert");
            assertFalse(m.isAnnotationPresent(Update.class), mapperClass.getSimpleName() + "." + m.getName() + " 不应存在 @Update");
            assertFalse(m.isAnnotationPresent(Delete.class), mapperClass.getSimpleName() + "." + m.getName() + " 不应存在 @Delete");
        }
    }

    private static String extractSqlBlock(String xml, String statementId) {
        String marker = "id=\"" + statementId + "\"";
        int start = xml.indexOf(marker);
        assertTrue(start >= 0, "XML 中未找到语句 id=" + statementId);
        int end = xml.indexOf("</update>", start);
        assertTrue(end > start, "XML 中未找到闭合标签 </update> for id=" + statementId);
        return xml.substring(start, end);
    }
}
