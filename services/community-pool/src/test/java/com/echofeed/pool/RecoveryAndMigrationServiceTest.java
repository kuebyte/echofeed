package com.echofeed.pool;

import com.echofeed.api.pool.dto.RecoveryResultDTO;
import com.echofeed.api.pool.dto.RecoveryRunRequestDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.CommunityInvertedIndexEntity;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.manager.InvertedIndexCacheManager;
import com.echofeed.pool.manager.PostHashMapper;
import com.echofeed.pool.manager.PostMetadataLoader;
import com.echofeed.pool.mapper.CommunityInvertedIndexMapper;
import com.echofeed.pool.mapper.PostMapper;
import com.echofeed.pool.mapper.PostScenePinMapper;
import com.echofeed.pool.mapper.PostStatisticsMapper;
import com.echofeed.pool.mapper.PostTagRelationMapper;
import com.echofeed.pool.service.MigrationService;
import com.echofeed.pool.service.RecoveryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.protocol.ScoredEntry;
import org.springframework.core.task.SimpleAsyncTaskExecutor;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证游标分页数据恢复（dry_run / 分布式锁 / Spring 托管虚拟线程执行器）及 XML {@code insertIgnoreBatch} 冷启动迁移。
 */
@ExtendWith(MockitoExtension.class)
class RecoveryAndMigrationServiceTest {

    @Mock
    private InvertedIndexCacheManager invertedIndexCacheManager;
    @Mock
    private PostMapper postMapper;
    @Mock
    private PostTagRelationMapper tagRelationMapper;
    @Mock
    private PostStatisticsMapper statisticsMapper;
    @Mock
    private PostScenePinMapper scenePinMapper;
    @Mock
    private CommunityInvertedIndexMapper invertedIndexMapper;
    @Mock
    private RedissonClient redissonClient;
    @Mock
    private RLock recoveryLock;

    private PostMetadataLoader postMetadataLoader;
    private PostHashMapper postHashMapper;
    private SimpleAsyncTaskExecutor virtualExecutor;

    @BeforeAll
    static void initMyBatisPlusCache() {
        MyBatisPlusTestSupport.initEntityLambdaCache(PostScenePinEntity.class);
    }

    @BeforeEach
    void setUp() {
        postMetadataLoader = new PostMetadataLoader(
                postMapper, tagRelationMapper, statisticsMapper, scenePinMapper, (org.springframework.core.task.AsyncTaskExecutor) null);
        postHashMapper = new PostHashMapper(new ObjectMapper());
        virtualExecutor = new SimpleAsyncTaskExecutor("pool-vt-test-");
        virtualExecutor.setVirtualThreads(true);
    }

    @Test
    void recoveryDryRunShouldUseCursorPaginationAndGenerateSampleCommands() {
        PostEntity post1 = samplePost(701L);
        PostEntity post2 = samplePost(705L);

        doReturn(List.of()).when(scenePinMapper).selectList(any());
        // batchSize=1 验证游标从 0 -> 701 -> 705 递增翻页
        when(postMapper.listForRecoveryAfterId(PoolConstants.TARGET_AUDIENCE_DISCOVER, 0L, 1))
                .thenReturn(List.of(post1));
        when(postMapper.listForRecoveryAfterId(PoolConstants.TARGET_AUDIENCE_DISCOVER, 701L, 1))
                .thenReturn(List.of(post2));
        when(postMapper.listForRecoveryAfterId(PoolConstants.TARGET_AUDIENCE_DISCOVER, 705L, 1))
                .thenReturn(List.of());
        when(tagRelationMapper.findTagsByPostIds(any())).thenReturn(List.of());
        when(statisticsMapper.findByPostIds(any())).thenReturn(List.of());

        RecoveryService recoveryService = new RecoveryService(
                invertedIndexCacheManager, postMapper, postMetadataLoader, postHashMapper, null, virtualExecutor);
        RecoveryResultDTO res = recoveryService.executeRecovery("discover", 1, true, false, false);

        assertThat(res.isDryRun()).isTrue();
        assertThat(res.getForwardWritten()).isEqualTo(2);
        assertThat(res.getInvertedWritten()).isEqualTo(2);
        assertThat(res.getTotalProcessed()).isEqualTo(4);
        assertThat(res.getCommands()).anyMatch(c -> c.startsWith("HSET community:post:701 "));
        assertThat(res.getCommands()).anyMatch(c -> c.equals("ZADD community:feed:inverted:discover 1750000000 701"));
        verify(invertedIndexCacheManager, never()).writeRecoveryBatch(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void migrationShouldBatchInsertIgnoreToPgAndZaddNxToRedis() {
        when(invertedIndexCacheManager.isAvailable()).thenReturn(true);
        when(invertedIndexCacheManager.exists(PoolRedisKeys.LEGACY_DISCOVER_INVERTED_KEY)).thenReturn(true);
        when(invertedIndexCacheManager.zRangeWithScores(PoolRedisKeys.LEGACY_DISCOVER_INVERTED_KEY))
                .thenReturn(List.of(
                        new ScoredEntry<>(1750000000.0, "801"),
                        new ScoredEntry<>(1750000005.0, "802")
                ));

        MigrationService migrationService = new MigrationService(invertedIndexCacheManager, invertedIndexMapper);
        int count = migrationService.migrateDiscoverInvertedIfNeeded();

        assertThat(count).isEqualTo(2);
        ArgumentCaptor<List<CommunityInvertedIndexEntity>> batchCaptor = ArgumentCaptor.forClass(List.class);
        verify(invertedIndexMapper).insertIgnoreBatch(batchCaptor.capture());
        assertThat(batchCaptor.getValue())
                .extracting(CommunityInvertedIndexEntity::getPostId)
                .containsExactly(801L, 802L);
        verify(invertedIndexCacheManager).zAddBatch(
                eq(PoolRedisKeys.DISCOVER_INVERTED_INDEX),
                eq(Map.of("801", 1750000000.0, "802", 1750000005.0)),
                eq(true)
        );
    }

    @Test
    void executeRecoveryShouldAcquireRedissonLockAndReleaseSafelyInFinally() throws Exception {
        when(redissonClient.getLock(PoolRedisKeys.RECOVERY_LOCK_KEY)).thenReturn(recoveryLock);
        when(recoveryLock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(true);
        when(recoveryLock.isHeldByCurrentThread()).thenReturn(true);
        doReturn(List.of()).when(scenePinMapper).selectList(any());
        when(postMapper.listForRecoveryAfterId(PoolConstants.TARGET_AUDIENCE_DISCOVER, 0L, 200)).thenReturn(List.of());

        RecoveryService recoveryService = new RecoveryService(
                invertedIndexCacheManager, postMapper, postMetadataLoader, postHashMapper, redissonClient, virtualExecutor);
        RecoveryResultDTO res = recoveryService.executeRecovery("discover", 200, true, false, false);

        assertThat(res.getTotalProcessed()).isZero();
        verify(recoveryLock).tryLock(0L, -1L, TimeUnit.SECONDS);
        verify(recoveryLock).isHeldByCurrentThread();
        verify(recoveryLock).unlock();
    }

    @Test
    void executeRecoveryShouldRejectWith409ConflictWhenDistributedLockHeldByAnotherReplica() throws Exception {
        when(redissonClient.getLock(PoolRedisKeys.RECOVERY_LOCK_KEY)).thenReturn(recoveryLock);
        when(recoveryLock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(false);

        RecoveryService recoveryService = new RecoveryService(
                invertedIndexCacheManager, postMapper, postMetadataLoader, postHashMapper, redissonClient, virtualExecutor);

        assertThatThrownBy(() -> recoveryService.executeRecovery("discover", 200, false, false, false))
                .isInstanceOf(BusinessException.class)
                .hasMessage("recovery already running")
                .extracting(ex -> ((BusinessException) ex).getHttpStatus())
                .isEqualTo(409);

        verify(postMapper, never()).listForRecoveryAfterId(anyInt(), anyLong(), anyInt());
        verify(invertedIndexCacheManager, never()).writeRecoveryBatch(any());
        verify(recoveryLock, never()).unlock();
    }

    @Test
    void executeRecoveryShouldReleaseLockWhenExceptionOccursAndSkipUnlockWhenNotHeld() throws Exception {
        when(redissonClient.getLock(PoolRedisKeys.RECOVERY_LOCK_KEY)).thenReturn(recoveryLock);
        when(recoveryLock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(true);
        when(recoveryLock.isHeldByCurrentThread()).thenReturn(true);
        when(scenePinMapper.selectList(any())).thenThrow(new RuntimeException("db timeout"));

        RecoveryService recoveryService = new RecoveryService(
                invertedIndexCacheManager, postMapper, postMetadataLoader, postHashMapper, redissonClient, virtualExecutor);

        assertThatThrownBy(() -> recoveryService.executeRecovery("discover", 200, false, false, false))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("db timeout");
        verify(recoveryLock).unlock();

        RLock expiredLock = org.mockito.Mockito.mock(RLock.class);
        when(redissonClient.getLock(PoolRedisKeys.RECOVERY_LOCK_KEY)).thenReturn(expiredLock);
        when(expiredLock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(true);
        when(expiredLock.isHeldByCurrentThread()).thenReturn(false);
        doReturn(List.of()).when(scenePinMapper).selectList(any());
        when(postMapper.listForRecoveryAfterId(PoolConstants.TARGET_AUDIENCE_FEATURED, 0L, 200)).thenReturn(List.of());

        recoveryService.executeRecovery("featured", 200, true, false, false);
        verify(expiredLock).isHeldByCurrentThread();
        verify(expiredLock, never()).unlock();
    }

    @Test
    void runAsyncShouldAcquireAndReleaseDistributedLockOnSameManagedVirtualThread() throws Exception {
        AtomicReference<Thread> lockAcquireThread = new AtomicReference<>();
        AtomicReference<Thread> lockReleaseThread = new AtomicReference<>();
        CountDownLatch unlockedLatch = new CountDownLatch(1);

        when(redissonClient.getLock(PoolRedisKeys.RECOVERY_LOCK_KEY)).thenReturn(recoveryLock);
        when(recoveryLock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenAnswer(inv -> {
            lockAcquireThread.set(Thread.currentThread());
            return true;
        });
        when(recoveryLock.isHeldByCurrentThread()).thenAnswer(inv ->
                Thread.currentThread().equals(lockAcquireThread.get()));
        doAnswer(inv -> {
            lockReleaseThread.set(Thread.currentThread());
            unlockedLatch.countDown();
            return null;
        }).when(recoveryLock).unlock();

        doReturn(List.of()).when(scenePinMapper).selectList(any());
        when(postMapper.listForRecoveryAfterId(PoolConstants.TARGET_AUDIENCE_DISCOVER, 0L, 200)).thenReturn(List.of());

        RecoveryService recoveryService = new RecoveryService(
                invertedIndexCacheManager, postMapper, postMetadataLoader, postHashMapper, redissonClient, virtualExecutor);
        RecoveryRunRequestDTO req = RecoveryRunRequestDTO.builder()
                .scene("discover")
                .dryRun(true)
                .build();

        recoveryService.runAsync(req);

        assertThat(unlockedLatch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(lockAcquireThread.get()).isNotNull();
        assertThat(lockAcquireThread.get().isVirtual()).isTrue();
        assertThat(lockAcquireThread.get().getName()).startsWith("pool-vt-test-");
        assertThat(lockReleaseThread.get()).isSameAs(lockAcquireThread.get());
        verify(recoveryLock).unlock();
    }

    @Test
    void runAsyncShouldRejectWithConflictWhenAnotherReplicaHoldsDistributedLock() throws Exception {
        when(redissonClient.getLock(PoolRedisKeys.RECOVERY_LOCK_KEY)).thenReturn(recoveryLock);
        when(recoveryLock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(false);
        when(recoveryLock.isLocked()).thenReturn(true);

        RecoveryService recoveryService = new RecoveryService(
                invertedIndexCacheManager, postMapper, postMetadataLoader, postHashMapper, redissonClient, virtualExecutor);
        RecoveryRunRequestDTO req = RecoveryRunRequestDTO.builder().scene("both").build();

        assertThatThrownBy(() -> recoveryService.runAsync(req))
                .isInstanceOf(BusinessException.class)
                .hasMessage("recovery already running");

        verify(postMapper, never()).listForRecoveryAfterId(anyInt(), anyLong(), anyInt());
        verify(invertedIndexCacheManager, never()).writeRecoveryBatch(any());
        verify(recoveryLock, never()).unlock();
        assertThat(recoveryService.status().isRunning()).isTrue();

        when(recoveryLock.isLocked()).thenReturn(false);
        assertThat(recoveryService.status().isRunning()).isFalse();
    }

    private static PostEntity samplePost(long id) {
        PostEntity post = new PostEntity();
        post.setId(id);
        post.setPostId(id);
        post.setTitle("恢复样本帖-" + id);
        post.setStatus(PoolConstants.POST_STATUS_PUBLISHED);
        post.setIsDeleted(false);
        post.setPostType(PoolConstants.POST_TYPE_IMAGE_TEXT);
        post.setCoverType(PoolConstants.COVER_TYPE_IMAGE);
        post.setCoverImageUrl("http://img/" + id + ".jpg");
        post.setTargetAudience(List.of(1));
        post.setSourceSpace("公共广场");
        post.setPublishedAt(1750000000L);
        post.setUpdatedAt(1750000000L);
        return post;
    }
}
