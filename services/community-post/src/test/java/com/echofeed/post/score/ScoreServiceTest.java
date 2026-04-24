package com.echofeed.post.score;

import com.echofeed.api.account.dto.SpaceInfoDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.redis.DistributedLockHelper;
import com.echofeed.post.MyBatisPlusTestSupport;
import com.echofeed.post.common.CommentFeaturedHook;
import com.echofeed.post.common.PostFeaturedHook;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.score.converter.ScoreConverter;
import com.echofeed.post.score.entity.ScoreCommentRow;
import com.echofeed.post.score.entity.ScoreContentFeatureRow;
import com.echofeed.post.score.entity.ScoreContentStateEntity;
import com.echofeed.post.score.entity.ScoreCreatorMonthSnapshotEntity;
import com.echofeed.post.score.entity.ScoreLedgerEntity;
import com.echofeed.post.score.entity.ScoreLedgerSummaryRow;
import com.echofeed.post.score.entity.ScoreLedgerViewRow;
import com.echofeed.post.score.entity.ScoreMonthPublicationEntity;
import com.echofeed.post.score.entity.ScorePostRow;
import com.echofeed.post.score.entity.ScoreSnapshotBatchEntity;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import com.echofeed.post.score.enums.ScoreBatchStatus;
import com.echofeed.post.score.enums.ScoreContentType;
import com.echofeed.post.score.enums.ScoreEvent;
import com.echofeed.post.score.enums.ScoreRankStatus;
import com.echofeed.post.score.enums.ScoreSource;
import com.echofeed.post.score.manager.ScoreCalculationManager;
import com.echofeed.post.score.manager.ScoreCalculationManager.ContentFacts;
import com.echofeed.post.score.mapper.ScoreContentMapper;
import com.echofeed.post.score.mapper.ScoreContentStateMapper;
import com.echofeed.post.score.mapper.ScoreCreatorMonthSnapshotMapper;
import com.echofeed.post.score.mapper.ScoreLedgerMapper;
import com.echofeed.post.score.mapper.ScoreMonthPublicationMapper;
import com.echofeed.post.score.mapper.ScoreSnapshotBatchMapper;
import com.echofeed.post.score.mapper.ScoreSpaceMonthSnapshotMapper;
import com.echofeed.post.score.service.AdminScoreQueryService;
import com.echofeed.post.score.service.ContributionRankQueryService;
import com.echofeed.post.score.service.ScoreBatchService;
import com.echofeed.post.score.service.ScoreConcurrentException;
import com.echofeed.post.score.service.ScoreReconcileService;
import com.echofeed.post.score.task.ScoreBatchTask;
import com.echofeed.post.score.util.ScoreTimeHelper;
import com.echofeed.post.score.vo.BatchRunVO;
import com.echofeed.post.score.vo.FeatureVO;
import com.echofeed.post.score.vo.ScoreRecordsVO;
import com.echofeed.post.score.vo.ScoreRulesVO;
import com.echofeed.post.score.vo.SpaceDetailVO;
import com.echofeed.post.score.vo.SpaceMonthlyVO;
import com.echofeed.post.score.vo.SpaceRecordsVO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RLock;
import org.springframework.http.HttpStatus;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 贡献积分 4 个聚焦服务（{@link ScoreReconcileService}、{@link ScoreBatchService}、
 * {@link ContributionRankQueryService}、{@link AdminScoreQueryService}）与 {@link ScoreBatchTask} 单元测试：
 * 覆盖精选同事务对账、并发冲突退避重试、游标分片全量对账、PG GROUP BY SQL 下推汇总、僵死批次超时回收、
 * 跨空间权限拦截与 7 份 XML Mapper 合法性校验。
 */
@ExtendWith(MockitoExtension.class)
class ScoreServiceTest {

    private static final Instant START = ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant();
    private static final Instant DAY = ZonedDateTime.of(2026, 11, 10, 9, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant();
    private static final LocalDate NOV = LocalDate.of(2026, 11, 1);
    private static final LocalDate DEC = LocalDate.of(2026, 12, 1);

    @Mock
    private ScoreContentMapper contentMapper;
    @Mock
    private ScoreContentStateMapper stateMapper;
    @Mock
    private ScoreLedgerMapper ledgerMapper;
    @Mock
    private ScoreSnapshotBatchMapper batchMapper;
    @Mock
    private ScoreMonthPublicationMapper publicationMapper;
    @Mock
    private ScoreSpaceMonthSnapshotMapper spaceSnapshotMapper;
    @Mock
    private ScoreCreatorMonthSnapshotMapper creatorSnapshotMapper;
    @Mock
    private AccountManager accountManager;

    @BeforeAll
    static void initMyBatisPlusLambdaCache() {
        MyBatisPlusTestSupport.initEntityLambdaCache(
                ScoreContentStateEntity.class,
                ScoreLedgerEntity.class,
                ScoreSnapshotBatchEntity.class,
                ScoreMonthPublicationEntity.class,
                ScoreSpaceMonthSnapshotEntity.class,
                ScoreCreatorMonthSnapshotEntity.class
        );
    }

    private static Clock fixedClock(Instant instant) {
        return Clock.fixed(instant, ScoreTimeHelper.ZONE);
    }

    private static ScorePostRow discoverPostRow() {
        ScorePostRow row = new ScorePostRow();
        row.setId(1L);
        row.setContentSource(1);
        row.setTargetAudience(List.of(1, 2));
        row.setContributorUserId(11L);
        row.setSourceAuthor("作者甲");
        row.setSourceSpaceId(100L);
        row.setSourceSpace("探索空间");
        row.setAnonymousEnabled(false);
        row.setIsDeleted(false);
        row.setStatus(1);
        row.setPublishedAt(DAY.getEpochSecond());
        row.setUpdatedAt(DAY.getEpochSecond());
        return row;
    }

    @Test
    void postScoreFactsPredicateCoversAllInvalidCases() {
        assertTrue(ScoreCalculationManager.postScoreFacts(discoverPostRow(), START, DAY).valid());

        ScorePostRow nonCreator = discoverPostRow();
        nonCreator.setContentSource(2);
        assertFalse(ScoreCalculationManager.postScoreFacts(nonCreator, START, DAY).valid());

        ScorePostRow officialFeatured = discoverPostRow();
        officialFeatured.setContentSource(3);
        officialFeatured.setIsFeatured(true);
        officialFeatured.setFirstFeaturedAt(DAY);
        ContentFacts officialFacts = ScoreCalculationManager.postScoreFacts(officialFeatured, START, DAY);
        assertFalse(officialFacts.valid());
        assertTrue(ScoreCalculationManager.planChanges(officialFacts, Map.of(), START).isEmpty());

        ScorePostRow noDiscover = discoverPostRow();
        noDiscover.setTargetAudience(List.of(2));
        assertFalse(ScoreCalculationManager.postScoreFacts(noDiscover, START, DAY).valid());

        ScorePostRow noContributor = discoverPostRow();
        noContributor.setContributorUserId(null);
        assertFalse(ScoreCalculationManager.postScoreFacts(noContributor, START, DAY).valid());

        ScorePostRow noSpace = discoverPostRow();
        noSpace.setSourceSpaceId(0L);
        assertFalse(ScoreCalculationManager.postScoreFacts(noSpace, START, DAY).valid());

        ScorePostRow anonymous = discoverPostRow();
        anonymous.setAnonymousEnabled(true);
        assertFalse(ScoreCalculationManager.postScoreFacts(anonymous, START, DAY).valid());

        ScorePostRow offline = discoverPostRow();
        offline.setStatus(2);
        assertFalse(ScoreCalculationManager.postScoreFacts(offline, START, DAY).valid());

        ScorePostRow deleted = discoverPostRow();
        deleted.setIsDeleted(true);
        assertFalse(ScoreCalculationManager.postScoreFacts(deleted, START, DAY).valid());

        ScorePostRow lateBind = discoverPostRow();
        Instant nextMonth = ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant();
        lateBind.setUpdatedAt(nextMonth.getEpochSecond());
        assertEquals(nextMonth, ScoreCalculationManager.postScoreFacts(lateBind, START, DAY).validSince());

        ScorePostRow preLaunch = discoverPostRow();
        preLaunch.setPublishedAt(START.minusSeconds(3600).getEpochSecond());
        assertNull(ScoreCalculationManager.postScoreFacts(preLaunch, START, DAY).validSince());
    }

    @Test
    void commentScoreFactsPredicateAndDeletedAt() {
        ScoreCommentRow base = new ScoreCommentRow();
        base.setId(5L);
        base.setScene("discover");
        base.setAuthorId(21L);
        base.setAuthorName("评论作者");
        base.setAuthorSpaceId(200L);
        base.setAuthorSpaceName("交流空间");
        base.setIsAnonymous(false);
        base.setStatus(1);
        base.setDeleted(0);
        base.setPublishedAt(DAY.getEpochSecond());
        base.setUpdatedAt(LocalDateTime.ofInstant(DAY, ZoneOffset.UTC));

        ContentFacts validFacts = ScoreCalculationManager.commentScoreFacts(base, DAY);
        assertTrue(validFacts.exists());
        assertTrue(validFacts.valid());
        assertEquals(200L, validFacts.spaceId());

        base.setIsAnonymous(true);
        assertFalse(ScoreCalculationManager.commentScoreFacts(base, DAY).valid());

        base.setIsAnonymous(false);
        base.setScene("featured");
        ContentFacts featuredScene = ScoreCalculationManager.commentScoreFacts(base, DAY);
        assertFalse(featuredScene.exists());
        assertFalse(featuredScene.valid());

        base.setScene("discover");
        Instant delTime = DAY.plusSeconds(3600);
        base.setDeleted(1);
        base.setDeletedAt(delTime.getEpochSecond());
        ContentFacts deletedFacts = ScoreCalculationManager.commentScoreFacts(base, DAY);
        assertFalse(deletedFacts.valid());
        assertTrue(deletedFacts.deleted());
        assertEquals(delTime, deletedFacts.changedAt());
    }

    @Test
    void disabledScoreConfigSkipsBatchAndStillReturnsRules() {
        ScoreCalculationManager calc = ScoreCalculationManager.forTest(null, Set.of(), fixedClock(DAY));
        ScoreReconcileService reconcileService = new ScoreReconcileService(
                contentMapper, stateMapper, ledgerMapper, calc, PostTransactionHelper.noOp(), null, null);
        ScoreBatchService batchService = new ScoreBatchService(
                reconcileService, calc, batchMapper, ledgerMapper, publicationMapper,
                spaceSnapshotMapper, creatorSnapshotMapper, PostTransactionHelper.noOp());
        ContributionRankQueryService rankQueryService = new ContributionRankQueryService(
                calc, publicationMapper, spaceSnapshotMapper, creatorSnapshotMapper,
                contentMapper, ScoreConverter.INSTANCE, accountManager, null);

        assertFalse(batchService.isEnabled());
        assertThrows(BusinessException.class, () -> calc.resolveMonth(""));
        BatchRunVO res = batchService.runBatch(DAY);
        assertTrue(res.isSkipped());
        assertEquals(0L, res.getBatchId());

        ScoreRulesVO rules = rankQueryService.rules();
        assertEquals(2, rules.getItems().size());
        assertEquals("POST", rules.getItems().get(0).getContentType());
        assertEquals(10, rules.getItems().get(0).getBasePoints());
        assertEquals(20, rules.getItems().get(0).getFeaturedPoints());
        assertEquals("COMMENT", rules.getItems().get(1).getContentType());
        assertEquals(2, rules.getItems().get(1).getBasePoints());
        assertEquals(8, rules.getItems().get(1).getFeaturedPoints());
    }

    @Test
    void setFeaturedRejectionTriggersNoSideEffectsAndSuccessNotifiesHooks() {
        AtomicBoolean postHookCalled = new AtomicBoolean(false);
        AtomicBoolean commentHookCalled = new AtomicBoolean(false);
        PostFeaturedHook postHook = new PostFeaturedHook() {
            @Override
            public ContentSummary findPostSummary(long postId) {
                return null;
            }

            @Override
            public void onPostFeaturedChanged(long postId, boolean featured, OffsetDateTime featuredAt) {
                postHookCalled.set(true);
            }
        };
        CommentFeaturedHook commentHook = new CommentFeaturedHook() {
            @Override
            public PostFeaturedHook.ContentSummary findCommentSummary(long commentId) {
                return null;
            }

            @Override
            public void onCommentFeaturedChanged(long commentId, boolean featured, OffsetDateTime featuredAt) {
                commentHookCalled.set(true);
            }
        };

        ScoreCalculationManager calc = ScoreCalculationManager.forTest(START, Set.of(), fixedClock(DAY));
        ScoreReconcileService reconcileService = new ScoreReconcileService(
                contentMapper, stateMapper, ledgerMapper, calc, PostTransactionHelper.noOp(), postHook, commentHook);

        // 拒绝场景：不触发对账与钩子
        when(contentMapper.updatePostFeatured(276L, true, DAY, NOV)).thenReturn(0);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> reconcileService.setFeatured(ScoreContentType.POST, 276L, true));
        assertEquals(HttpStatus.NOT_FOUND.value(), ex.getHttpStatus());
        assertFalse(postHookCalled.get());
        verify(contentMapper, never()).selectPostRow(anyLong());

        // 成功场景：同事务完成对账并触发钩子
        when(contentMapper.updatePostFeatured(277L, true, DAY, NOV)).thenReturn(1);
        ScorePostRow row = discoverPostRow();
        row.setId(277L);
        row.setIsFeatured(true);
        row.setFirstFeaturedAt(DAY);
        when(contentMapper.selectPostRow(277L)).thenReturn(row);
        when(stateMapper.selectList(any())).thenReturn(List.of());
        when(ledgerMapper.insertIdempotent(any())).thenReturn(1);
        when(stateMapper.insertIdempotent(any())).thenReturn(1);
        ScoreContentFeatureRow featRow = new ScoreContentFeatureRow();
        featRow.setId(277L);
        featRow.setIsFeatured(true);
        featRow.setFirstFeaturedAt(DAY);
        when(contentMapper.selectPostContentFeatures(List.of(277L))).thenReturn(List.of(featRow));

        FeatureVO postOut = reconcileService.setFeatured(ScoreContentType.POST, 277L, true);
        assertEquals(277L, postOut.getId());
        assertTrue(postOut.isFeatured());
        assertEquals(DAY.getEpochSecond(), postOut.getFirstFeaturedAt());
        assertTrue(postHookCalled.get());
        verify(ledgerMapper, times(2)).insertIdempotent(any());

        // 评论精选成功触发 CommentFeaturedHook
        when(contentMapper.updateCommentFeatured(88L, true, DAY, NOV)).thenReturn(1);
        when(contentMapper.selectCommentRow(88L)).thenReturn(null);
        when(contentMapper.selectCommentContentFeatures(List.of(88L))).thenReturn(List.of());
        reconcileService.setFeatured(ScoreContentType.COMMENT, 88L, true);
        assertTrue(commentHookCalled.get());
    }

    @Test
    void reconcileRetriesOnConcurrentConflictAndBatchShardsReconcileAll() {
        ScoreCalculationManager calc = ScoreCalculationManager.forTest(START, Set.of(), fixedClock(DAY));
        ScoreReconcileService reconcileService = new ScoreReconcileService(
                contentMapper, stateMapper, ledgerMapper, calc, PostTransactionHelper.noOp(), null, null);

        ScorePostRow post1 = discoverPostRow();
        post1.setId(1L);
        ScorePostRow post2 = discoverPostRow();
        post2.setId(2L);

        // 单内容对账：首次账本幂等键冲突，第 2 次退避重试成功
        when(contentMapper.selectPostRow(1L)).thenReturn(post1);
        when(stateMapper.selectList(any())).thenReturn(List.of());
        when(ledgerMapper.insertIdempotent(any())).thenReturn(0, 1);
        when(stateMapper.insertIdempotent(any())).thenReturn(1);
        reconcileService.reconcile(ScoreContentType.POST, 1L);
        verify(ledgerMapper, times(2)).insertIdempotent(any());

        // 单内容对账：连续 3 次冲突耗尽退避重试后抛出 ScoreConcurrentException
        when(ledgerMapper.insertIdempotent(any())).thenReturn(0);
        assertThrows(ScoreConcurrentException.class, () -> reconcileService.reconcile(ScoreContentType.POST, 1L));

        // 批量分片对账：2 篇帖子仅发起 1 次 selectCreatorPostBatch + 1 次批量 stateMapper.selectList
        when(contentMapper.selectCreatorPostBatch(0L, 200)).thenReturn(List.of(post1, post2));
        when(contentMapper.selectDiscoverCommentBatch(0L, 200)).thenReturn(List.of());
        when(ledgerMapper.insertIdempotent(any())).thenReturn(1);
        when(stateMapper.insertIdempotent(any())).thenReturn(1);
        reconcileService.reconcileAll();
        verify(contentMapper, times(1)).selectCreatorPostBatch(0L, 200);
        verify(contentMapper, never()).selectPostRow(2L);
    }

    @Test
    void scoreReconcileHookTriggersBatchCommentCascadeCleanup() {
        ScoreCalculationManager calc = ScoreCalculationManager.forTest(START, Set.of(), fixedClock(DAY));
        ScoreReconcileService reconcileService = new ScoreReconcileService(
                contentMapper, stateMapper, ledgerMapper, calc, PostTransactionHelper.noOp(), null, null);

        when(contentMapper.selectCommentRow(300L)).thenReturn(null);
        when(stateMapper.selectDeletedCommentsStillScored()).thenReturn(List.of(301L, 302L));
        when(contentMapper.selectCommentRowsByIds(List.of(301L, 302L))).thenReturn(List.of());

        reconcileService.onCommentRemoved(300L, OffsetDateTime.now(ScoreTimeHelper.ZONE));

        verify(stateMapper).selectDeletedCommentsStillScored();
        verify(contentMapper).selectCommentRow(300L);
        verify(contentMapper).selectCommentRowsByIds(List.of(301L, 302L));
    }

    @Test
    void spaceDetailAuthorizationEnforcesTopThreeOrOwnSpaceOnly() {
        ScoreCalculationManager calc = ScoreCalculationManager.forTest(START, Set.of(), fixedClock(DAY));
        ContributionRankQueryService rankQueryService = new ContributionRankQueryService(
                calc, publicationMapper, spaceSnapshotMapper, creatorSnapshotMapper,
                contentMapper, ScoreConverter.INSTANCE, accountManager, null);

        ScoreMonthPublicationEntity pub = new ScoreMonthPublicationEntity();
        pub.setBatchId(7L);
        pub.setMonth(NOV);
        pub.setPublishedAt(DAY);
        when(publicationMapper.selectOne(any())).thenReturn(pub);

        ScoreCreatorMonthSnapshotEntity creator = new ScoreCreatorMonthSnapshotEntity();
        creator.setUserId(11L);
        creator.setUserName("测试创作者");
        creator.setPoints(10);
        when(creatorSnapshotMapper.selectCount(any())).thenReturn(1L);
        when(creatorSnapshotMapper.selectPositiveCreators(eq(7L), eq(NOV), anyLong(), anyInt(), anyInt()))
                .thenReturn(List.of(creator));

        // Top 3 空间允许任意用户及无空间用户查看
        when(spaceSnapshotMapper.selectOne(any())).thenReturn(snapshot(200L, "第三名空间", 30, 3));
        SpaceDetailVO top3Resp = rankQueryService.spaceDetail(NOV, 100L, 200L, "0", 20);
        assertEquals(200L, top3Resp.getSpaceId());
        assertEquals(1, top3Resp.getCreators().size());
        assertEquals(1, rankQueryService.spaceDetail(NOV, 0L, 200L, "0", 20).getCreators().size());

        // 自身所属空间（第 5 名）允许查看
        when(spaceSnapshotMapper.selectOne(any())).thenReturn(snapshot(100L, "我的空间", 10, 5));
        assertEquals(100L, rankQueryService.spaceDetail(NOV, 100L, 100L, "0", 20).getSpaceId());

        // 非前三且非自身空间 -> 403 space_detail_forbidden，且绝不查询创作者快照
        when(spaceSnapshotMapper.selectOne(any())).thenReturn(snapshot(300L, "第四名空间", 20, 4));
        BusinessException forbidden = assertThrows(BusinessException.class,
                () -> rankQueryService.spaceDetail(NOV, 100L, 300L, "0", 20));
        assertEquals(HttpStatus.FORBIDDEN.value(), forbidden.getHttpStatus());
        assertEquals(403, forbidden.getCode());
        assertEquals(ScoreRankStatus.REASON_SPACE_DETAIL_FORBIDDEN, forbidden.getReason());
        verify(creatorSnapshotMapper, never()).selectPositiveCreators(eq(7L), eq(NOV), eq(300L), anyInt(), anyInt());

        // 尚未发布快照时，仅允许查看自身空间
        when(publicationMapper.selectOne(any())).thenReturn(null);
        assertEquals(100L, rankQueryService.spaceDetail(NOV, 100L, 100L, "", 20).getSpaceId());
        BusinessException forbiddenNoPub = assertThrows(BusinessException.class,
                () -> rankQueryService.spaceDetail(NOV, 100L, 200L, "", 20));
        assertEquals(ScoreRankStatus.REASON_SPACE_DETAIL_FORBIDDEN, forbiddenNoPub.getReason());
    }

    @Test
    void spaceMonthlyMergesValidZeroSpacesViaAccountManagerAndFailsClosed() {
        ScoreCalculationManager calc = ScoreCalculationManager.forTest(START, Set.of(), fixedClock(DAY));
        AdminScoreQueryService adminQueryService = new AdminScoreQueryService(
                calc, publicationMapper, spaceSnapshotMapper, ledgerMapper,
                contentMapper, ScoreConverter.INSTANCE, accountManager);

        ScoreMonthPublicationEntity pub = new ScoreMonthPublicationEntity();
        pub.setBatchId(1L);
        pub.setMonth(NOV);
        pub.setCutoffAt(DAY);
        pub.setPublishedAt(DAY);
        pub.setRevised(true);
        pub.setDelayed(true);
        when(publicationMapper.selectOne(any())).thenReturn(pub);

        List<ScoreSpaceMonthSnapshotEntity> snapshots = List.of(
                snapshot(9L, "正分空间", 30, 1),
                snapshot(8L, "历史停用空间", 10, 2),
                snapshot(4L, "撤回清零空间", 0, null)
        );
        when(spaceSnapshotMapper.selectSnapshots(1L, NOV, null, 0, 0)).thenReturn(snapshots);
        when(accountManager.listAllValidSpaces()).thenReturn(List.of(
                spaceInfo(714997450778629L, "Demo活跃空间"),
                spaceInfo(2L, "零分空间"),
                spaceInfo(9L, "正分空间"),
                spaceInfo(4L, "撤回清零空间")
        ));

        SpaceMonthlyVO p1 = adminQueryService.spaceMonthly(NOV, 0L, "", 1, 2);
        assertEquals(5L, p1.getTotal());
        assertEquals(List.of(9L, 8L), p1.getList().stream().map(it -> it.getSpaceId()).toList());
        assertTrue(p1.isRevised());
        assertTrue(p1.isDelayed());

        SpaceMonthlyVO p2 = adminQueryService.spaceMonthly(NOV, 0L, "", 2, 2);
        assertEquals(List.of(2L, 4L), p2.getList().stream().map(it -> it.getSpaceId()).toList());
        assertNull(p2.getList().get(0).getRank());

        SpaceMonthlyVO kw = adminQueryService.spaceMonthly(NOV, 0L, " demo活跃 ", 1, 20);
        assertEquals(1L, kw.getTotal());
        assertEquals(714997450778629L, kw.getList().getFirst().getSpaceId());

        // 目录不可用时 fail-closed 抛异常
        when(accountManager.listAllValidSpaces()).thenThrow(new IllegalStateException("directory down"));
        assertThrows(IllegalStateException.class, () -> adminQueryService.spaceMonthly(NOV, 0L, "", 1, 20));
    }

    @Test
    void contentRecordsMergesSameOperationAndMonthRecordsUsesMergedSummarySql() {
        ScoreCalculationManager calc = ScoreCalculationManager.forTest(START, Set.of(), fixedClock(DAY));
        AdminScoreQueryService adminQueryService = new AdminScoreQueryService(
                calc, publicationMapper, spaceSnapshotMapper, ledgerMapper,
                contentMapper, ScoreConverter.INSTANCE, accountManager);

        ScoreLedgerEntity baseGrant = ledger(1L, 100L, ScoreSource.POST_BASE, ScoreEvent.GRANT, 10, DAY);
        ScoreLedgerEntity featGrant = ledger(2L, 100L, ScoreSource.POST_FEATURED, ScoreEvent.GRANT, 20, DAY);
        ScoreLedgerEntity revoke = ledger(3L, 100L, ScoreSource.POST_BASE, ScoreEvent.OFFLINE_REVOKE, -10, DAY.plusSeconds(120));
        when(ledgerMapper.selectList(any())).thenReturn(List.of(baseGrant, featGrant, revoke));

        ScoreRecordsVO records = adminQueryService.contentRecords(ScoreContentType.POST, 100L, 1, 20);
        assertEquals(20, records.getTotalPoints());
        assertEquals(2L, records.getTotal());
        assertEquals("GRANT", records.getList().get(0).getOperation());
        assertEquals(30, records.getList().get(0).getDelta());
        assertEquals(2, records.getList().get(0).getSources().size());
        assertEquals("OFFLINE_REVOKE", records.getList().get(1).getOperation());

        ScoreMonthPublicationEntity pub = new ScoreMonthPublicationEntity();
        pub.setBatchId(3L);
        pub.setMonth(NOV);
        pub.setCutoffAt(DAY.plusSeconds(3600));
        pub.setPublishedAt(DAY.plusSeconds(3600));
        when(publicationMapper.selectOne(any())).thenReturn(pub);

        when(ledgerMapper.summarizeMonthLedger(eq(NOV), eq(pub.getCutoffAt()), eq(500L), isNull(), eq((short) 1)))
                .thenReturn(new ScoreLedgerSummaryRow(1L, 10));
        when(ledgerMapper.selectMonthLedgerIds(eq(NOV), eq(pub.getCutoffAt()), eq(500L), isNull(), eq((short) 1), eq(0), eq(20)))
                .thenReturn(List.of(9L));

        ScoreLedgerViewRow viewRow = new ScoreLedgerViewRow();
        viewRow.setId(9L);
        viewRow.setContentType((short) 1);
        viewRow.setContentId(100L);
        viewRow.setSource((short) 1);
        viewRow.setEvent((short) 1);
        viewRow.setDelta(10);
        viewRow.setUserId(11L);
        viewRow.setUserName("作者甲");
        viewRow.setSpaceId(500L);
        viewRow.setSpaceName("研发空间");
        viewRow.setAttributedMonth(NOV);
        viewRow.setOccurredAt(DAY);
        viewRow.setOriginOccurredAt(DAY);
        viewRow.setContentTitle("深度实践文章");
        viewRow.setContentDeleted(false);
        when(ledgerMapper.selectLedgerViewsByIds(List.of(9L))).thenReturn(List.of(viewRow));

        SpaceRecordsVO monthRecords = adminQueryService.monthRecords(NOV, 500L, "", ScoreContentType.POST, 1, 20);
        assertEquals(10, monthRecords.getNetPoints());
        assertEquals(1L, monthRecords.getTotal());
        assertEquals("POST_BASE", monthRecords.getList().getFirst().getSource());
        assertEquals("GRANT", monthRecords.getList().getFirst().getEvent());
        assertEquals("深度实践文章", monthRecords.getList().getFirst().getContentTitle());
    }

    @Test
    @SuppressWarnings("unchecked")
    void batchServiceUsesPgGroupByPushdownAndDetectsHistoricalRevision() {
        Instant decNoon = ScoreTimeHelper.cutoffFor(
                ZonedDateTime.of(2026, 12, 15, 13, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant());
        ScoreCalculationManager calc = ScoreCalculationManager.forTest(START, Set.of(200L), fixedClock(decNoon.plusSeconds(30)));
        ScoreReconcileService reconcileService = new ScoreReconcileService(
                contentMapper, stateMapper, ledgerMapper, calc, PostTransactionHelper.noOp(), null, null);
        ScoreBatchService batchService = new ScoreBatchService(
                reconcileService, calc, batchMapper, ledgerMapper, publicationMapper,
                spaceSnapshotMapper, creatorSnapshotMapper, PostTransactionHelper.noOp());

        when(batchMapper.startBatch(eq(decNoon), eq(ScoreBatchStatus.RUNNING.getCode()),
                eq("{2026-11-01,2026-12-01}"), any(), eq(ScoreBatchStatus.FAILED.getCode()), any()))
                .thenReturn(77L);
        when(contentMapper.selectCreatorPostBatch(0L, 200)).thenReturn(List.of());
        when(contentMapper.selectDiscoverCommentBatch(0L, 200)).thenReturn(List.of());

        ScoreMonthPublicationEntity oldNovPub = new ScoreMonthPublicationEntity();
        oldNovPub.setMonth(NOV);
        oldNovPub.setBatchId(10L);
        oldNovPub.setRevised(false);
        when(publicationMapper.selectList(any())).thenReturn(List.of(oldNovPub));
        when(spaceSnapshotMapper.selectSnapshots(10L, NOV, null, 0, 0))
                .thenReturn(List.of(snapshot(100L, "旧空间A", 50, 1)));

        // PG GROUP BY 下推返回聚合行：空间 200 被排除，空间 100 积分由 50 降为 30（触发历史月修订）
        when(ledgerMapper.aggregateSpaceSnapshots(NOV, decNoon)).thenReturn(List.of(
                snapshot(200L, "排除空间", 99, null),
                snapshot(100L, "空间A", 30, null)
        ));
        when(ledgerMapper.aggregateSpaceSnapshots(DEC, decNoon)).thenReturn(List.of());
        ScoreCreatorMonthSnapshotEntity novCreator = new ScoreCreatorMonthSnapshotEntity();
        novCreator.setSpaceId(100L);
        novCreator.setUserId(11L);
        novCreator.setUserName("作者甲");
        novCreator.setPoints(30);
        when(ledgerMapper.aggregateCreatorSnapshots(NOV, decNoon)).thenReturn(List.of(novCreator));
        when(ledgerMapper.aggregateCreatorSnapshots(DEC, decNoon)).thenReturn(List.of());

        BatchRunVO out = batchService.runBatch(decNoon);
        assertEquals(77L, out.getBatchId());
        assertFalse(out.isSkipped());
        assertEquals(2, out.getMonths());

        // 校验 PG 下推聚合按月调用、空间排名正确跳过排除空间 200、且 11 月发布指针 revised=true
        verify(ledgerMapper).aggregateSpaceSnapshots(NOV, decNoon);
        verify(ledgerMapper).aggregateSpaceSnapshots(DEC, decNoon);
        ArgumentCaptor<List<ScoreSpaceMonthSnapshotEntity>> spaceCaptor = ArgumentCaptor.forClass(List.class);
        verify(spaceSnapshotMapper).insertBatch(spaceCaptor.capture());
        List<ScoreSpaceMonthSnapshotEntity> persistedSpaces = spaceCaptor.getValue();
        assertEquals(2, persistedSpaces.size());
        assertEquals(200L, persistedSpaces.get(0).getSpaceId());
        assertNull(persistedSpaces.get(0).getRank());
        assertEquals(100L, persistedSpaces.get(1).getSpaceId());
        assertEquals(1, persistedSpaces.get(1).getRank());

        ArgumentCaptor<ScoreMonthPublicationEntity> pubCaptor = ArgumentCaptor.forClass(ScoreMonthPublicationEntity.class);
        verify(publicationMapper, times(2)).upsertMonotonic(pubCaptor.capture());
        assertTrue(pubCaptor.getAllValues().stream()
                .filter(p -> NOV.equals(p.getMonth())).findFirst().orElseThrow().getRevised());
    }

    @Test
    void runBatchFailsSafelyOnReconcileErrorAndTaskRetries() {
        Instant cutoff = ScoreTimeHelper.cutoffFor(DAY);
        ScoreCalculationManager calc = ScoreCalculationManager.forTest(START, Set.of(), fixedClock(cutoff.plusSeconds(60)));
        ScoreReconcileService reconcileService = new ScoreReconcileService(
                contentMapper, stateMapper, ledgerMapper, calc, PostTransactionHelper.noOp(), null, null);
        ScoreBatchService batchService = new ScoreBatchService(
                reconcileService, calc, batchMapper, ledgerMapper, publicationMapper,
                spaceSnapshotMapper, creatorSnapshotMapper, PostTransactionHelper.noOp());

        when(batchMapper.startBatch(eq(cutoff), eq(ScoreBatchStatus.RUNNING.getCode()), any(), any(),
                eq(ScoreBatchStatus.FAILED.getCode()), any())).thenReturn(7L);
        when(contentMapper.selectCreatorPostBatch(0L, 200)).thenReturn(List.of(discoverPostRow()));
        when(contentMapper.selectDiscoverCommentBatch(0L, 200)).thenReturn(List.of());
        when(contentMapper.selectPostRow(1L)).thenReturn(discoverPostRow());
        when(stateMapper.selectList(any())).thenReturn(List.of());
        // 第 1 轮连续冲突耗尽退避重试（1 次 fast-path + 3 次 reconcile 重试 = 4 次返回 0），第 2 轮成功
        when(ledgerMapper.insertIdempotent(any())).thenReturn(0, 0, 0, 0, 1);
        when(stateMapper.insertIdempotent(any())).thenReturn(1);
        when(ledgerMapper.aggregateSpaceSnapshots(any(), eq(cutoff))).thenReturn(List.of());
        when(ledgerMapper.aggregateCreatorSnapshots(any(), eq(cutoff))).thenReturn(List.of());
        when(publicationMapper.selectList(any())).thenReturn(List.of());

        CommunityPostProperties props = new CommunityPostProperties();
        props.getScore().setBatchEnabled(true);
        ScoreBatchTask task = new ScoreBatchTask(batchService, props, null);

        // 第 1 轮失败：标记批次失败且标记旧月延迟，不聚合账本，水位不推进
        task.tick();
        verify(publicationMapper, times(1)).markDelayedIfOlderThanBatch(eq(7L), anyList());
        verify(ledgerMapper, never()).aggregateSpaceSnapshots(any(), any());
        verify(publicationMapper, never()).upsertMonotonic(any());

        // 第 2 轮重试恢复成功并推进水位，第 3 轮短路不再触发
        task.tick();
        verify(publicationMapper, times(1)).upsertMonotonic(any());
        task.tick();
        verify(publicationMapper, times(1)).upsertMonotonic(any());
    }

    @Test
    void bug12TaskUsesRedissonLockAndAdvancesWatermarkOnlyWhenNotSkipped() throws Exception {
        DistributedLockHelper lockHelper = mock(DistributedLockHelper.class);
        RLock lock = mock(RLock.class);
        Instant cutoff = ScoreTimeHelper.cutoffFor(DAY);
        when(lockHelper.getLock("community:score:batch:lock:" + cutoff.getEpochSecond())).thenReturn(lock);
        when(lock.tryLock(0L, -1L, TimeUnit.SECONDS)).thenReturn(false, true, true);

        ScoreCalculationManager calc = ScoreCalculationManager.forTest(START, Set.of(), fixedClock(cutoff.plusSeconds(60)));
        ScoreReconcileService reconcileService = new ScoreReconcileService(
                contentMapper, stateMapper, ledgerMapper, calc, PostTransactionHelper.noOp(), null, null);
        ScoreBatchService batchService = new ScoreBatchService(
                reconcileService, calc, batchMapper, ledgerMapper, publicationMapper,
                spaceSnapshotMapper, creatorSnapshotMapper, PostTransactionHelper.noOp());

        // 第 2 轮 startBatch 返回 null（skipped=true）；第 3 轮成功抢占返回 11L
        when(batchMapper.startBatch(eq(cutoff), eq(ScoreBatchStatus.RUNNING.getCode()), any(), any(),
                eq(ScoreBatchStatus.FAILED.getCode()), any())).thenReturn(null, 11L);
        when(contentMapper.selectCreatorPostBatch(0L, 200)).thenReturn(List.of());
        when(contentMapper.selectDiscoverCommentBatch(0L, 200)).thenReturn(List.of());
        when(ledgerMapper.aggregateSpaceSnapshots(any(), eq(cutoff))).thenReturn(List.of());
        when(ledgerMapper.aggregateCreatorSnapshots(any(), eq(cutoff))).thenReturn(List.of());
        when(publicationMapper.selectList(any())).thenReturn(List.of());

        CommunityPostProperties props = new CommunityPostProperties();
        props.getScore().setBatchEnabled(true);
        ScoreBatchTask task = new ScoreBatchTask(batchService, props, lockHelper);

        // 第 1 轮：分布式锁竞争失败 -> 跳过执行、不释放锁、不推进水位
        task.tick();
        verify(batchMapper, never()).startBatch(any(), eq(ScoreBatchStatus.RUNNING.getCode()), any(), any(),
                eq(ScoreBatchStatus.FAILED.getCode()), any());
        verify(lockHelper, never()).unlockSafely(any());

        // 第 2 轮：抢到锁但批次返回 skipped=true -> 必须释放锁且不得推进水位
        task.tick();
        verify(batchMapper, times(1)).startBatch(eq(cutoff), eq(ScoreBatchStatus.RUNNING.getCode()), any(), any(),
                eq(ScoreBatchStatus.FAILED.getCode()), any());
        verify(publicationMapper, never()).upsertMonotonic(any());
        verify(lockHelper, times(1)).unlockSafely(lock);

        // 第 3 轮：继续重试并实际发布成功，推进本地水位
        task.tick();
        verify(batchMapper, times(2)).startBatch(eq(cutoff), eq(ScoreBatchStatus.RUNNING.getCode()), any(), any(),
                eq(ScoreBatchStatus.FAILED.getCode()), any());
        verify(publicationMapper, times(1)).upsertMonotonic(any());
        verify(lockHelper, times(2)).unlockSafely(lock);

        // 第 4 轮：本地水位已推进，直接短路不再抢锁
        task.tick();
        verify(lock, times(3)).tryLock(0L, -1L, TimeUnit.SECONDS);
    }

    @Test
    void bug12StartBatchReclaimsStaleRunningBatchAfterConfiguredTimeoutAndXmlMappersValid() throws Exception {
        CommunityPostProperties props = new CommunityPostProperties();
        props.getScore().setScoringStartAt(START.toString());
        Instant cutoff = ScoreTimeHelper.cutoffFor(DAY);
        Instant now = cutoff.plusSeconds(2400);
        ScoreCalculationManager calc = new ScoreCalculationManager(props).withClock(fixedClock(now));
        ScoreReconcileService reconcileService = new ScoreReconcileService(
                contentMapper, stateMapper, ledgerMapper, calc, PostTransactionHelper.noOp(), null, null);
        ScoreBatchService batchService = new ScoreBatchService(
                reconcileService, calc, batchMapper, ledgerMapper, publicationMapper,
                spaceSnapshotMapper, creatorSnapshotMapper, PostTransactionHelper.noOp());

        // 默认 30 分钟超时：校验 staleBefore = now - 30m
        when(batchMapper.startBatch(
                eq(cutoff),
                eq(ScoreBatchStatus.RUNNING.getCode()),
                eq("{2026-11-01}"),
                eq(now),
                eq(ScoreBatchStatus.FAILED.getCode()),
                eq(now.minus(Duration.ofMinutes(30)))
        )).thenReturn(null);
        assertTrue(batchService.runBatch(cutoff).isSkipped());

        // 自定义 45 分钟超时：校验 staleBefore = now - 45m
        props.getScore().setBatchRunningTimeout(Duration.ofMinutes(45));
        when(batchMapper.startBatch(
                eq(cutoff),
                eq(ScoreBatchStatus.RUNNING.getCode()),
                eq("{2026-11-01}"),
                eq(now),
                eq(ScoreBatchStatus.FAILED.getCode()),
                eq(now.minus(Duration.ofMinutes(45)))
        )).thenReturn(null);
        assertTrue(batchService.runBatch(cutoff).isSkipped());

        // 校验全部 7 份 score XML Mapper 语法合法及关键 SQL 契约
        List<String> xmlFiles = List.of(
                "mapper/score/ScoreContentMapper.xml",
                "mapper/score/ScoreContentStateMapper.xml",
                "mapper/score/ScoreCreatorMonthSnapshotMapper.xml",
                "mapper/score/ScoreLedgerMapper.xml",
                "mapper/score/ScoreMonthPublicationMapper.xml",
                "mapper/score/ScoreSnapshotBatchMapper.xml",
                "mapper/score/ScoreSpaceMonthSnapshotMapper.xml"
        );
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setValidating(false);
        dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        for (String path : xmlFiles) {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(in, "缺失 XML Mapper 资源: " + path);
                assertNotNull(dbf.newDocumentBuilder().parse(in), "XML 语法解析失败: " + path);
            }
        }

        String batchXml = readClasspath("mapper/score/ScoreSnapshotBatchMapper.xml");
        assertTrue(batchXml.contains("tbl_score_snapshot_batch.status = #{runningStatus}"));
        assertTrue(batchXml.contains("tbl_score_snapshot_batch.started_at &lt;= #{staleBefore}"));

        String ledgerXml = readClasspath("mapper/score/ScoreLedgerMapper.xml");
        assertTrue(ledgerXml.contains("id=\"monthLedgerWhere\""));
        assertTrue(ledgerXml.contains("id=\"summarizeMonthLedger\""));
        assertTrue(ledgerXml.contains("GROUP BY attributed_month, space_id"));
        assertTrue(ledgerXml.contains("GROUP BY attributed_month, space_id, user_id"));

        String contentXml = readClasspath("mapper/score/ScoreContentMapper.xml");
        assertTrue(contentXml.contains("id=\"selectFeaturedPostIds\""));
        assertTrue(contentXml.contains("SELECT id"));
    }

    private String readClasspath(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "缺失资源: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static ScoreSpaceMonthSnapshotEntity snapshot(long spaceId, String name, int total, Integer rank) {
        ScoreSpaceMonthSnapshotEntity row = new ScoreSpaceMonthSnapshotEntity();
        row.setSpaceId(spaceId);
        row.setSpaceName(name);
        row.setTotalPoints(total);
        row.setPostBase(total);
        row.setPostFeatured(0);
        row.setCommentBase(0);
        row.setCommentFeatured(0);
        row.setRank(rank);
        row.setContributorCount(total > 0 ? 1 : 0);
        row.setFeaturedPostCount(0);
        return row;
    }

    private static SpaceInfoDTO spaceInfo(long spaceId, String name) {
        return SpaceInfoDTO.builder().spaceId(spaceId).name(name).build();
    }

    private static ScoreLedgerEntity ledger(long id, long contentId, ScoreSource source, ScoreEvent event, int delta, Instant at) {
        ScoreLedgerEntity entity = new ScoreLedgerEntity();
        entity.setId(id);
        entity.setContentType(ScoreContentType.POST.getCode());
        entity.setContentId(contentId);
        entity.setSource(source.getCode());
        entity.setEvent(event.getCode());
        entity.setDelta(delta);
        entity.setUserId(11L);
        entity.setUserName("创作者甲");
        entity.setSpaceId(100L);
        entity.setSpaceName("研发空间");
        entity.setAttributedMonth(NOV);
        entity.setOccurredAt(at);
        entity.setOriginOccurredAt(DAY);
        return entity;
    }
}
