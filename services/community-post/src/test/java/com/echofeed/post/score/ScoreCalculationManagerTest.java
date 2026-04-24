package com.echofeed.post.score;

import com.echofeed.post.score.entity.ScoreContentStateEntity;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import com.echofeed.post.score.enums.ScoreContentType;
import com.echofeed.post.score.enums.ScoreEvent;
import com.echofeed.post.score.enums.ScoreSource;
import com.echofeed.post.score.enums.ScoreStatus;
import com.echofeed.post.score.manager.ScoreCalculationManager;
import com.echofeed.post.score.manager.ScoreCalculationManager.ContentFacts;
import com.echofeed.post.score.manager.ScoreCalculationManager.PlannedChange;
import com.echofeed.post.score.util.ScoreTimeHelper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ScoreCalculationManager} 与 {@link ScoreTimeHelper} 核心算法单元测试：
 * 覆盖规则枚举分值、幂等对账规划、状态机迁移、四级空间排序、排除空间递补、历史修订比对及上海时区工具。
 */
class ScoreCalculationManagerTest {

    private static final Instant START = ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant();
    private static final Instant T1 = ZonedDateTime.of(2026, 11, 10, 9, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant();
    private static final Instant T2 = ZonedDateTime.of(2026, 12, 3, 9, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant();

    private static ContentFacts validPost(
            boolean valid, boolean deleted, long spaceId, Instant validSince, Instant featuredAt, Instant changedAt
    ) {
        return new ContentFacts(
                ScoreContentType.POST, 7L, true, valid, deleted,
                11L, "创作者甲", spaceId, "研发空间", validSince, featuredAt, changedAt
        );
    }

    private static Map<ScoreSource, ScoreContentStateEntity> apply(
            Map<ScoreSource, ScoreContentStateEntity> states,
            List<PlannedChange> changes
    ) {
        for (PlannedChange c : changes) {
            ScoreContentStateEntity prev = states.get(c.source());
            if (c.insert()) {
                states.put(c.source(), c.toNewStateEntity(ScoreContentType.POST, 7L, c.occurredAt()));
            } else if (prev != null) {
                ScoreContentStateEntity next = new ScoreContentStateEntity();
                next.setContentType(prev.getContentType());
                next.setContentId(prev.getContentId());
                next.setSource(prev.getSource());
                next.setUserId(prev.getUserId());
                next.setSpaceId(prev.getSpaceId());
                next.setAttributedMonth(prev.getAttributedMonth());
                next.setPoints(prev.getPoints());
                next.setStatus(c.newStatus().getCode());
                next.setFirstOccurredAt(prev.getFirstOccurredAt());
                next.setUpdatedAt(c.occurredAt());
                next.setVersion((prev.getVersion() != null ? prev.getVersion() : 0) + 1);
                states.put(c.source(), next);
            }
        }
        return states;
    }

    private static int sumDelta(List<PlannedChange> changes) {
        int total = 0;
        for (PlannedChange c : changes) {
            total += c.delta();
        }
        return total;
    }

    @Test
    void rulesMatchExpectedPoints() {
        assertEquals(10, ScoreSource.POST_BASE.getPoints());
        assertEquals(20, ScoreSource.POST_FEATURED.getPoints());
        assertEquals(2, ScoreSource.COMMENT_BASE.getPoints());
        assertEquals(8, ScoreSource.COMMENT_FEATURED.getPoints());
        assertEquals("POST_BASE", ScoreSource.sourceCode(1));
        assertEquals("COMMENT_FEATURED", ScoreSource.sourceCode(4));
        assertEquals("GRANT", ScoreEvent.eventCode(1));
        assertEquals("OFFLINE_REVOKE", ScoreEvent.eventCode(2));
        assertEquals("ONLINE_RESTORE", ScoreEvent.eventCode(3));
        assertEquals("DELETE_REVOKE", ScoreEvent.eventCode(4));
    }

    @Test
    void grantIsIdempotent() {
        Map<ScoreSource, ScoreContentStateEntity> states = new EnumMap<>(ScoreSource.class);
        ContentFacts facts = validPost(true, false, 100L, T1, null, T1);

        List<PlannedChange> first = ScoreCalculationManager.planChanges(facts, states, START);
        assertEquals(1, first.size());
        assertEquals(10, first.getFirst().delta());
        assertEquals(ScoreTimeHelper.monthOf(T1), first.getFirst().month());
        assertEquals("grant:1:7:1", first.getFirst().idempotencyKey());

        apply(states, first);
        List<PlannedChange> repeat = ScoreCalculationManager.planChanges(facts, states, START);
        assertTrue(repeat.isEmpty(), "重复对账必须幂等无变化");
    }

    @Test
    void preLaunchContentMustNotGrant() {
        ContentFacts facts = validPost(true, false, 100L, START.minusSeconds(1), null, START.minusSeconds(1));
        assertTrue(ScoreCalculationManager.planChanges(facts, Map.of(), START).isEmpty());
    }

    @Test
    void offlineRevokeAndRestoreKeepOriginalMonthAndDistinctKeys() {
        Map<ScoreSource, ScoreContentStateEntity> states = new EnumMap<>(ScoreSource.class);
        Instant featuredAt = T1.plusSeconds(3600);
        ContentFacts online = validPost(true, false, 100L, T1, featuredAt, T1);

        apply(states, ScoreCalculationManager.planChanges(online, states, START));
        assertEquals(2, states.size());

        ContentFacts offline = validPost(false, false, 100L, T1, featuredAt, T2);
        List<PlannedChange> revokeChanges = ScoreCalculationManager.planChanges(offline, states, START);
        assertEquals(-30, sumDelta(revokeChanges));
        assertEquals(ScoreTimeHelper.monthOf(T1), revokeChanges.getFirst().month());
        assertEquals(T2, revokeChanges.getFirst().occurredAt());
        assertEquals(ScoreEvent.OFFLINE_REVOKE, revokeChanges.getFirst().event());

        apply(states, revokeChanges);
        assertTrue(ScoreCalculationManager.planChanges(offline, states, START).isEmpty(), "重复下架不得重复扣分");

        ContentFacts restored = validPost(true, false, 100L, T1, featuredAt, T2.plusSeconds(3600));
        List<PlannedChange> restoreChanges = ScoreCalculationManager.planChanges(restored, states, START);
        assertEquals(30, sumDelta(restoreChanges));
        assertEquals(ScoreEvent.ONLINE_RESTORE, restoreChanges.getFirst().event());

        apply(states, restoreChanges);
        List<PlannedChange> secondRevoke = ScoreCalculationManager.planChanges(offline, states, START);
        assertNotEquals(revokeChanges.getFirst().idempotencyKey(), secondRevoke.getFirst().idempotencyKey());
    }

    @Test
    void anonymousWhileOfflineStaysRevoked() {
        Map<ScoreSource, ScoreContentStateEntity> states = new EnumMap<>(ScoreSource.class);
        apply(states, ScoreCalculationManager.planChanges(validPost(true, false, 100L, T1, null, T1), states, START));

        ContentFacts offlineOrAnon = validPost(false, false, 100L, T1, null, T2);
        apply(states, ScoreCalculationManager.planChanges(offlineOrAnon, states, START));

        assertTrue(ScoreCalculationManager.planChanges(offlineOrAnon, states, START).isEmpty());
    }

    @Test
    void firstValidLaterGrantsAtLaterMonth() {
        Map<ScoreSource, ScoreContentStateEntity> states = new EnumMap<>(ScoreSource.class);
        assertTrue(ScoreCalculationManager.planChanges(validPost(false, false, 100L, T1, null, T1), states, START).isEmpty());

        List<PlannedChange> granted = ScoreCalculationManager.planChanges(validPost(true, false, 100L, T2, null, T2), states, START);
        assertEquals(1, granted.size());
        assertEquals(ScoreTimeHelper.monthOf(T2), granted.getFirst().month());
    }

    @Test
    void deleteAfterRevokeWritesZeroAndBecomesTerminal() {
        Map<ScoreSource, ScoreContentStateEntity> states = new EnumMap<>(ScoreSource.class);
        apply(states, ScoreCalculationManager.planChanges(validPost(true, false, 100L, T1, null, T1), states, START));
        apply(states, ScoreCalculationManager.planChanges(validPost(false, false, 100L, T1, null, T2), states, START));

        ContentFacts deleted = validPost(false, true, 100L, T1, null, T2.plusSeconds(60));
        List<PlannedChange> delChanges = ScoreCalculationManager.planChanges(deleted, states, START);
        assertEquals(1, delChanges.size());
        assertEquals(0, delChanges.getFirst().delta());
        assertEquals(ScoreStatus.DELETED, delChanges.getFirst().newStatus());
        assertEquals(ScoreEvent.DELETE_REVOKE, delChanges.getFirst().event());

        apply(states, delChanges);
        assertTrue(ScoreCalculationManager.planChanges(deleted, states, START).isEmpty(), "已删除终态不得再发生变更");
    }

    @Test
    void unfeatureDoesNotTouchLedgerAndFeaturedUsesFrozenSpace() {
        Map<ScoreSource, ScoreContentStateEntity> states = new EnumMap<>(ScoreSource.class);
        apply(states, ScoreCalculationManager.planChanges(validPost(true, false, 100L, T1, null, T1), states, START));

        // 即使内容后续变更归属空间到 999，精选分仍沿用基础分冻结的空间 100
        ContentFacts featuredAfterMove = validPost(true, false, 999L, T1, T2, T2);
        List<PlannedChange> featuredChanges = ScoreCalculationManager.planChanges(featuredAfterMove, states, START);
        assertEquals(1, featuredChanges.size());
        assertEquals(ScoreSource.POST_FEATURED, featuredChanges.getFirst().source());
        assertEquals(100L, featuredChanges.getFirst().spaceId());
        assertEquals(ScoreTimeHelper.monthOf(T2), featuredChanges.getFirst().month());

        apply(states, featuredChanges);
        assertTrue(ScoreCalculationManager.planChanges(featuredAfterMove, states, START).isEmpty());
    }

    @Test
    void rankSpaceSnapshotsEnforcesFourLevelTieBreakerAndExcludedPromotion() {
        ScoreSpaceMonthSnapshotEntity s100 = spaceRow(100L, "空间A", 30, 1, 1);
        ScoreSpaceMonthSnapshotEntity s200 = spaceRow(200L, "空间B", 30, 2, 0);
        ScoreSpaceMonthSnapshotEntity s300 = spaceRow(300L, "空间C", 10, 1, 0);
        ScoreSpaceMonthSnapshotEntity s500 = spaceRow(500L, "空间E", 0, 0, 0);

        List<ScoreSpaceMonthSnapshotEntity> ranked = ScoreCalculationManager.rankSpaceSnapshots(
                List.of(s100, s200, s300, s500), Set.of());
        assertEquals(4, ranked.size());
        assertEquals(200L, ranked.get(0).getSpaceId());
        assertEquals(1, ranked.get(0).getRank());
        assertEquals(100L, ranked.get(1).getSpaceId());
        assertEquals(2, ranked.get(1).getRank());
        assertEquals(300L, ranked.get(2).getSpaceId());
        assertEquals(3, ranked.get(2).getRank());
        assertEquals(500L, ranked.get(3).getSpaceId());
        assertNull(ranked.get(3).getRank());

        // 排除空间 200 后：空间 200 保留积分但 rank=null，空间 100 与 300 顺位递补为第 1、2 名
        List<ScoreSpaceMonthSnapshotEntity> excluded = ScoreCalculationManager.rankSpaceSnapshots(
                List.of(s100, s200, s300, s500), Set.of(200L));
        assertEquals(200L, excluded.get(0).getSpaceId());
        assertNull(excluded.get(0).getRank());
        assertEquals(30, excluded.get(0).getTotalPoints());
        assertEquals(1, excluded.get(1).getRank());
        assertEquals(2, excluded.get(2).getRank());
        assertNull(excluded.get(3).getRank());
    }

    @Test
    void isMonthSnapshotChangedDetectsRevisionAccurately() {
        ScoreSpaceMonthSnapshotEntity oldA = spaceRow(100L, "空间A", 30, 1, 1);
        oldA.setRank(1);
        ScoreSpaceMonthSnapshotEntity sameA = spaceRow(100L, "空间A", 30, 1, 1);
        sameA.setRank(1);
        assertFalse(ScoreCalculationManager.isMonthSnapshotChanged(List.of(oldA), List.of(sameA)));

        ScoreSpaceMonthSnapshotEntity revisedA = spaceRow(100L, "空间A", 10, 1, 0);
        revisedA.setRank(1);
        assertTrue(ScoreCalculationManager.isMonthSnapshotChanged(List.of(oldA), List.of(revisedA)));
        assertTrue(ScoreCalculationManager.isMonthSnapshotChanged(List.of(oldA), List.of()));
    }

    @Test
    void timeHelpersAndPendingFirstBatchMatchShanghaiRules() {
        Instant beforeNoon = ZonedDateTime.of(2026, 11, 10, 11, 59, 0, 0, ScoreTimeHelper.ZONE).toInstant();
        Instant yesterdayNoon = ScoreTimeHelper.latestCutoff(beforeNoon);
        assertEquals(9, yesterdayNoon.atZone(ScoreTimeHelper.ZONE).getDayOfMonth());
        assertEquals(12, yesterdayNoon.atZone(ScoreTimeHelper.ZONE).getHour());

        Instant exactNoon = beforeNoon.plusSeconds(60);
        Instant todayNoon = ScoreTimeHelper.latestCutoff(exactNoon);
        assertEquals(10, todayNoon.atZone(ScoreTimeHelper.ZONE).getDayOfMonth());

        assertEquals(2, ScoreTimeHelper.monthsBetween(START, T2).size());
        LocalDate parsed = ScoreTimeHelper.parseMonth("2026-11");
        assertEquals("2026-11", ScoreTimeHelper.formatMonth(parsed));
        assertEquals("{2026-11-01,2026-12-01}", ScoreTimeHelper.formatDateArrayLiteral(
                List.of(LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 1))));
        assertThrows(IllegalArgumentException.class, () -> ScoreTimeHelper.parseMonth("2026-1"));
        assertThrows(IllegalArgumentException.class, () -> ScoreTimeHelper.parseMonth("2026-13"));

        // UTC 11-30 15:30 等于 Asia/Shanghai 11-30 23:30，应归属 11 月
        Instant utcLateNov = ZonedDateTime.of(2026, 11, 30, 15, 30, 0, 0, ZoneOffset.UTC).toInstant();
        assertEquals(LocalDate.of(2026, 11, 1), ScoreTimeHelper.monthOf(utcLateNov));

        LocalDate nov = LocalDate.of(2026, 11, 1);
        assertTrue(ScoreTimeHelper.pendingFirstBatch(nov, ZonedDateTime.of(2026, 11, 1, 0, 5, 0, 0, ScoreTimeHelper.ZONE).toInstant()));
        assertTrue(ScoreTimeHelper.pendingFirstBatch(nov, ZonedDateTime.of(2026, 11, 1, 12, 10, 0, 0, ScoreTimeHelper.ZONE).toInstant()));
        assertFalse(ScoreTimeHelper.pendingFirstBatch(nov, ZonedDateTime.of(2026, 11, 1, 13, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant()));
        assertFalse(ScoreTimeHelper.pendingFirstBatch(nov, ZonedDateTime.of(2026, 12, 1, 0, 5, 0, 0, ScoreTimeHelper.ZONE).toInstant()));

        // 非法 size 与 cursor 静默回退
        assertEquals(0, ScoreTimeHelper.parseIntOrZero("invalid"));
        assertEquals(0, ScoreTimeHelper.parseIntOrZero(""));
        assertEquals(25, ScoreTimeHelper.parseIntOrZero(" 25 "));
        assertEquals(20, ScoreTimeHelper.parseCursorPage("bad", -5)[1]);
        assertEquals(0, ScoreTimeHelper.parseCursorPage("-9", 10)[0]);
    }

    private static ScoreSpaceMonthSnapshotEntity spaceRow(
            long spaceId, String name, int total, int contributors, int featuredPosts
    ) {
        ScoreSpaceMonthSnapshotEntity row = new ScoreSpaceMonthSnapshotEntity();
        row.setSpaceId(spaceId);
        row.setSpaceName(name);
        row.setTotalPoints(total);
        row.setPostBase(total);
        row.setPostFeatured(0);
        row.setCommentBase(0);
        row.setCommentFeatured(0);
        row.setContributorCount(contributors);
        row.setFeaturedPostCount(featuredPosts);
        return row;
    }
}
