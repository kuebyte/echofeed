package com.echofeed.post.score.manager;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.enums.ContentSource;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.score.entity.ScoreCommentRow;
import com.echofeed.post.score.entity.ScoreContentStateEntity;
import com.echofeed.post.score.entity.ScoreMonthPublicationEntity;
import com.echofeed.post.score.entity.ScorePostRow;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import com.echofeed.post.score.enums.ScoreContentType;
import com.echofeed.post.score.enums.ScoreEvent;
import com.echofeed.post.score.enums.ScoreRankStatus;
import com.echofeed.post.score.enums.ScoreSource;
import com.echofeed.post.score.enums.ScoreStatus;
import com.echofeed.post.score.util.ScoreTimeHelper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.echofeed.post.score.entity.ScoreLedgerEntity;

/**
 * 贡献积分规则计算与配置管理器（Manager 层）：
 * <ul>
 *     <li>统一管理积分上线起始时刻、排除空间集合、僵死批次超时与时钟读取；</li>
 *     <li>承接内容计分有效性谓词、状态机幂等对账规划（直接基于 {@link ScoreContentStateEntity}）、空间四级排序与历史月份修订判定。</li>
 * </ul>
 */
@Slf4j
@Component
public class ScoreCalculationManager {

    private static final Duration DEFAULT_BATCH_RUNNING_TIMEOUT = Duration.ofMinutes(30);

    private final CommunityPostProperties properties;
    private volatile Clock clock = Clock.system(ScoreTimeHelper.ZONE);

    public ScoreCalculationManager(CommunityPostProperties properties) {
        this.properties = properties != null ? properties : new CommunityPostProperties();
    }

    /**
     * 供单元测试构造固定配置与时钟的计算管理器实例。
     */
    public static ScoreCalculationManager forTest(Instant startAt, Set<Long> excludedSpaceIds, Clock clock) {
        CommunityPostProperties props = new CommunityPostProperties();
        props.getScore().setScoringStartAt(startAt != null ? startAt.toString() : "");
        if (excludedSpaceIds != null) {
            props.getScore().setExcludedSpaceIds(new ArrayList<>(excludedSpaceIds));
        }
        ScoreCalculationManager manager = new ScoreCalculationManager(props);
        if (clock != null) {
            manager.clock = clock;
        }
        return manager;
    }

    /**
     * 替换内部时钟（仅限单元测试使用）。
     */
    public ScoreCalculationManager withClock(Clock clock) {
        this.clock = clock != null ? clock : Clock.system(ScoreTimeHelper.ZONE);
        return this;
    }

    /**
     * 返回当前时刻。
     */
    public Instant now() {
        return clock.instant();
    }

    /**
     * 解析配置的积分上线起始时刻；未配置或非法时返回 null。
     */
    public Instant startAt() {
        CommunityPostProperties.ScoreConfig cfg = properties.getScore();
        if (cfg == null) {
            return null;
        }
        return parseScoringStartAt(cfg.getScoringStartAt());
    }

    /**
     * 积分模块是否已启用（配置了合法 {@code scoring-start-at}）。
     */
    public boolean isEnabled() {
        return startAt() != null;
    }

    /**
     * 返回不参与月度排名的排除空间 ID 集合。
     */
    public Set<Long> excludedSpaceIds() {
        CommunityPostProperties.ScoreConfig cfg = properties.getScore();
        if (cfg == null || cfg.getExcludedSpaceIds() == null || cfg.getExcludedSpaceIds().isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> set = new HashSet<>(cfg.getExcludedSpaceIds().size());
        for (Long id : cfg.getExcludedSpaceIds()) {
            if (id != null && id > 0L) {
                set.add(id);
            }
        }
        return Set.copyOf(set);
    }

    /**
     * 返回快照批次 RUNNING 状态僵死超时阈值（默认 30 分钟）。
     */
    public Duration batchRunningTimeout() {
        CommunityPostProperties.ScoreConfig cfg = properties.getScore();
        if (cfg != null) {
            Duration configured = cfg.getBatchRunningTimeout();
            if (configured != null && !configured.isNegative() && !configured.isZero()) {
                return configured;
            }
        }
        return DEFAULT_BATCH_RUNNING_TIMEOUT;
    }

    /**
     * 解析并校验查询月份（空串取当月；仅允许上线月 ~ 当月，越界或格式非法抛出 400）。
     */
    public LocalDate resolveMonth(String raw) {
        Instant start = startAt();
        if (start == null) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid month");
        }
        LocalDate currentMonth = ScoreTimeHelper.monthOf(now());
        LocalDate targetMonth = currentMonth;
        if (raw != null && !raw.isBlank()) {
            try {
                targetMonth = ScoreTimeHelper.parseMonth(raw.trim());
            } catch (IllegalArgumentException ex) {
                throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid month");
            }
        }
        LocalDate startMonth = ScoreTimeHelper.monthOf(start);
        if (targetMonth.isBefore(startMonth) || targetMonth.isAfter(currentMonth)) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid month");
        }
        return targetMonth;
    }

    /**
     * 返回可选月份列表（上线月 ~ 当月，倒序 YYYY-MM）。
     */
    public List<String> availableMonths() {
        Instant start = startAt();
        if (start == null) {
            return List.of();
        }
        List<LocalDate> months = ScoreTimeHelper.monthsBetween(start, now());
        List<String> out = new ArrayList<>(months.size());
        for (int i = months.size() - 1; i >= 0; i--) {
            out.add(ScoreTimeHelper.formatMonth(months.get(i)));
        }
        return out;
    }

    /**
     * 返回可选月份下限（上线月 YYYY-MM），未启用时返回空串。
     */
    public String startMonth() {
        Instant start = startAt();
        if (start == null) {
            return "";
        }
        return ScoreTimeHelper.formatMonth(ScoreTimeHelper.monthOf(start));
    }

    /**
     * 根据月度发布指针与当前时间解析榜单对外状态码。
     */
    public String resolveRankStatus(ScoreMonthPublicationEntity pub, LocalDate month) {
        if (pub == null) {
            if (ScoreTimeHelper.pendingFirstBatch(month, now())) {
                return ScoreRankStatus.PENDING_FIRST_BATCH.getCode();
            }
            return ScoreRankStatus.NO_SNAPSHOT.getCode();
        }
        if (Boolean.TRUE.equals(pub.getDelayed())) {
            return ScoreRankStatus.DELAYED.getCode();
        }
        return ScoreRankStatus.OK.getCode();
    }

    // -------------------------------------------------------------------------
    // 纯算法：内容事实谓词、状态机规划、空间排名与历史修订比对
    // -------------------------------------------------------------------------

    /**
     * 计算帖子计分事实谓词：创作者来源（content_source=1）、目标频道含主发现流（1）、
     * 已绑定创作者与空间、非匿名、未删除且已发布（status=1）。
     */
    public static ContentFacts postScoreFacts(ScorePostRow post, Instant startAt, Instant now) {
        long creatorId = (post.getContributorUserId() != null && post.getContributorUserId() > 0L)
                ? post.getContributorUserId()
                : 0L;
        long spaceId = safeLong(post.getSourceSpaceId());
        boolean discoverAudience = post.getTargetAudience() != null
                && post.getTargetAudience().contains(TargetAudience.DISCOVER.getCode());
        boolean valid = safeInt(post.getContentSource()) == ContentSource.CREATOR.getCode()
                && discoverAudience
                && creatorId > 0L
                && spaceId > 0L
                && !post.isAnonymousEnabled()
                && !post.isDeleted()
                && safeInt(post.getStatus()) == PostStatus.PUBLISHED.getCode();

        Instant changedAt = unixSecToInstant(post.getUpdatedAt());
        Instant validSince = null;
        Instant publishedAt = unixSecToInstant(post.getPublishedAt());
        if (publishedAt != null && (startAt == null || !publishedAt.isBefore(startAt))) {
            // 上线前已发布帖子永不计分；上线后首次有效时刻取发布与最近一次编辑（补绑来源）较晚者
            validSince = laterOf(publishedAt, changedAt);
        }
        if (changedAt == null) {
            changedAt = now;
        }
        return new ContentFacts(
                ScoreContentType.POST,
                safeLong(post.getId()),
                true,
                valid,
                post.isDeleted(),
                creatorId,
                nonNull(post.getSourceAuthor()),
                spaceId,
                nonNull(post.getSourceSpace()),
                validSince,
                post.getFirstFeaturedAt(),
                changedAt
        );
    }

    /**
     * 计算评论计分事实谓词：主发现流（scene='discover'）、非匿名、已公开（status=1）、未删除（deleted=0）；
     * 归属空间取发表时冻结的 {@code author_space_id}。
     */
    public static ContentFacts commentScoreFacts(ScoreCommentRow comment, Instant now) {
        boolean exists = PostConstants.SCENE_DISCOVER.equals(comment.getScene());
        boolean deleted = safeInt(comment.getDeleted()) != 0;
        long authorId = safeLong(comment.getAuthorId());
        long spaceId = safeLong(comment.getAuthorSpaceId());
        boolean valid = exists
                && !comment.isAnonymous()
                && safeInt(comment.getStatus()) == 1
                && !deleted
                && authorId > 0L
                && spaceId > 0L;

        Instant validSince = unixSecToInstant(comment.getPublishedAt());
        Instant changedAt = comment.getUpdatedAt() != null
                ? comment.getUpdatedAt().toInstant(ZoneOffset.UTC)
                : null;
        if (deleted) {
            Instant deletedAt = unixSecToInstant(comment.getDeletedAt());
            if (deletedAt != null) {
                changedAt = deletedAt;
            }
        }
        if (changedAt == null) {
            changedAt = now;
        }
        return new ContentFacts(
                ScoreContentType.COMMENT,
                safeLong(comment.getId()),
                exists,
                valid,
                deleted,
                authorId,
                nonNull(comment.getAuthorName()),
                spaceId,
                nonNull(comment.getAuthorSpaceName()),
                validSince,
                comment.getFirstFeaturedAt(),
                changedAt
        );
    }

    /**
     * 将单条内容的积分状态规划校正至与当前事实一致（直接基于 {@link ScoreContentStateEntity}，完全幂等）。
     * <ul>
     *     <li>已删除：迁移至 DELETED 终态（原为 GRANTED 时撤回分值，原为 REVOKED 时记录 0 分终结流水）；</li>
     *     <li>尚未计分且当前有效且满足授予门槛：首次授予（基础分按首次有效时间，精选分按首次精选时间）；</li>
     *     <li>原 GRANTED 但当前失效：下架撤回至 REVOKED（归属原月，不篡改首月）；</li>
     *     <li>原 REVOKED 且重新有效：恢复至 GRANTED；</li>
     *     <li>取消精选不改变内容有效性，不产生撤分流水。</li>
     * </ul>
     */
    public static List<PlannedChange> planChanges(
            ContentFacts facts,
            Map<ScoreSource, ScoreContentStateEntity> states,
            Instant startAt
    ) {
        if (facts == null || !facts.exists() || facts.type() == null) {
            return List.of();
        }
        Map<ScoreSource, ScoreContentStateEntity> safeStates = states != null ? states : Collections.emptyMap();
        List<PlannedChange> changes = new ArrayList<>();
        for (ScoreSource source : ScoreSource.sourcesOf(facts.type())) {
            ScoreContentStateEntity state = safeStates.get(source);
            ScoreStatus currentStatus = (state != null && state.getStatus() != null)
                    ? ScoreStatus.fromCode(state.getStatus())
                    : null;
            if (currentStatus == ScoreStatus.DELETED) {
                continue;
            }
            if (facts.deleted()) {
                if (state == null || currentStatus == null) {
                    continue;
                }
                int delta = (currentStatus == ScoreStatus.GRANTED) ? -safeInt(state.getPoints()) : 0;
                changes.add(buildTransition(facts, source, state, ScoreEvent.DELETE_REVOKE, delta, ScoreStatus.DELETED, facts.changedAt()));
            } else if (state == null || currentStatus == null) {
                PlannedChange granted = buildGrant(facts, source, safeStates, startAt);
                if (granted != null) {
                    changes.add(granted);
                }
            } else if (currentStatus == ScoreStatus.GRANTED && !facts.valid()) {
                changes.add(buildTransition(
                        facts, source, state, ScoreEvent.OFFLINE_REVOKE, -safeInt(state.getPoints()), ScoreStatus.REVOKED, facts.changedAt()));
            } else if (currentStatus == ScoreStatus.REVOKED && facts.valid()) {
                changes.add(buildTransition(
                        facts, source, state, ScoreEvent.ONLINE_RESTORE, safeInt(state.getPoints()), ScoreStatus.GRANTED, facts.changedAt()));
            }
        }
        return changes;
    }

    /**
     * 空间月度四级排序：总积分↓、有效贡献创作者数↓、精选帖子数↓、空间 ID↑；
     * 仅未在排除列表且总积分 > 0 的空间授予连续名次（从 1 起），其余 rank 置为 null。
     */
    public static List<ScoreSpaceMonthSnapshotEntity> rankSpaceSnapshots(
            List<ScoreSpaceMonthSnapshotEntity> input,
            Set<Long> excludedSpaces
    ) {
        if (input == null || input.isEmpty()) {
            return new ArrayList<>();
        }
        Set<Long> safeExcluded = excludedSpaces != null ? excludedSpaces : Collections.emptySet();
        List<ScoreSpaceMonthSnapshotEntity> result = new ArrayList<>(input);
        result.sort((a, b) -> {
            int totalCmp = Integer.compare(safeInt(b.getTotalPoints()), safeInt(a.getTotalPoints()));
            if (totalCmp != 0) {
                return totalCmp;
            }
            int contribCmp = Integer.compare(safeInt(b.getContributorCount()), safeInt(a.getContributorCount()));
            if (contribCmp != 0) {
                return contribCmp;
            }
            int featCmp = Integer.compare(safeInt(b.getFeaturedPostCount()), safeInt(a.getFeaturedPostCount()));
            if (featCmp != 0) {
                return featCmp;
            }
            return Long.compare(safeLong(a.getSpaceId()), safeLong(b.getSpaceId()));
        });
        int rank = 0;
        for (ScoreSpaceMonthSnapshotEntity item : result) {
            item.setRank(null);
            if (safeInt(item.getTotalPoints()) > 0 && !safeExcluded.contains(safeLong(item.getSpaceId()))) {
                rank++;
                item.setRank(rank);
            }
        }
        return result;
    }

    /**
     * 比对历史月份新旧两版空间快照是否存在积分或排名变化（用于标记历史修订 {@code revised}）。
     */
    public static boolean isMonthSnapshotChanged(
            List<ScoreSpaceMonthSnapshotEntity> oldRows,
            List<ScoreSpaceMonthSnapshotEntity> currentRows
    ) {
        Map<Long, Integer> oldTotals = new HashMap<>();
        Map<Long, Integer> oldRanks = new HashMap<>();
        if (oldRows != null) {
            for (ScoreSpaceMonthSnapshotEntity old : oldRows) {
                long sid = safeLong(old.getSpaceId());
                oldTotals.put(sid, safeInt(old.getTotalPoints()));
                oldRanks.put(sid, old.getRank() != null ? old.getRank() : 0);
            }
        }
        if (currentRows != null) {
            for (ScoreSpaceMonthSnapshotEntity current : currentRows) {
                long sid = safeLong(current.getSpaceId());
                int prevTotal = oldTotals.getOrDefault(sid, 0);
                int prevRank = oldRanks.getOrDefault(sid, 0);
                int curTotal = safeInt(current.getTotalPoints());
                int curRank = current.getRank() != null ? current.getRank() : 0;
                if (prevTotal != curTotal || prevRank != curRank) {
                    return true;
                }
                oldTotals.remove(sid);
            }
        }
        for (int remainingTotal : oldTotals.values()) {
            if (remainingTotal != 0) {
                return true;
            }
        }
        return false;
    }

    private static PlannedChange buildGrant(
            ContentFacts facts,
            ScoreSource source,
            Map<ScoreSource, ScoreContentStateEntity> states,
            Instant startAt
    ) {
        if (!facts.valid() || facts.creatorId() <= 0L || facts.spaceId() <= 0L) {
            return null;
        }
        Instant occurredAt = facts.validSince();
        long creatorId = facts.creatorId();
        long spaceId = facts.spaceId();
        if (source.isFeatured()) {
            if (facts.featuredAt() == null) {
                return null;
            }
            occurredAt = facts.featuredAt();
            // 精选分沿用基础分首次授予时冻结的创作者与归属空间
            for (ScoreSource baseSource : ScoreSource.sourcesOf(facts.type())) {
                ScoreContentStateEntity baseState = states.get(baseSource);
                if (baseState != null && !baseSource.isFeatured()) {
                    creatorId = safeLong(baseState.getUserId());
                    spaceId = safeLong(baseState.getSpaceId());
                }
            }
        }
        if (occurredAt == null || (startAt != null && occurredAt.isBefore(startAt))) {
            return null;
        }
        String key = String.format("grant:%d:%d:%d", facts.type().getCode(), facts.id(), source.getCode());
        return new PlannedChange(
                source,
                ScoreEvent.GRANT,
                source.getPoints(),
                source.getPoints(),
                creatorId,
                nonNull(facts.creatorName()),
                spaceId,
                nonNull(facts.spaceName()),
                ScoreTimeHelper.monthOf(occurredAt),
                occurredAt,
                occurredAt,
                ScoreStatus.GRANTED,
                true,
                0,
                key
        );
    }

    private static PlannedChange buildTransition(
            ContentFacts facts,
            ScoreSource source,
            ScoreContentStateEntity state,
            ScoreEvent event,
            int delta,
            ScoreStatus targetStatus,
            Instant changedAt
    ) {
        Instant occurredAt = changedAt;
        Instant firstOccurredAt = state.getFirstOccurredAt();
        if (occurredAt == null || (firstOccurredAt != null && occurredAt.isBefore(firstOccurredAt))) {
            occurredAt = firstOccurredAt;
        }
        int prevVersion = safeInt(state.getVersion());
        String key = String.format(
                "e%d:%d:%d:%d:%d",
                event.getCode(),
                facts.type().getCode(),
                facts.id(),
                source.getCode(),
                prevVersion
        );
        return new PlannedChange(
                source,
                event,
                delta,
                safeInt(state.getPoints()),
                safeLong(state.getUserId()),
                nonNull(facts.creatorName()),
                safeLong(state.getSpaceId()),
                nonNull(facts.spaceName()),
                ScoreTimeHelper.normalizeMonth(state.getAttributedMonth()),
                occurredAt,
                firstOccurredAt,
                targetStatus,
                false,
                prevVersion,
                key
        );
    }

    private static Instant parseScoringStartAt(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.trim()).toInstant();
        } catch (Exception ex) {
            log.warn("解析 echofeed.post.score.scoring-start-at 失败（积分模块已降级停用）: {}", raw);
            return null;
        }
    }

    private static Instant unixSecToInstant(Long sec) {
        return (sec != null && sec > 0L) ? Instant.ofEpochSecond(sec) : null;
    }

    private static Instant laterOf(Instant a, Instant b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return b.isAfter(a) ? b : a;
    }

    private static long safeLong(Long value) {
        return value != null ? value : 0L;
    }

    private static int safeInt(Number value) {
        return value != null ? value.intValue() : 0;
    }

    private static String nonNull(String s) {
        return s != null ? s : "";
    }

    /**
     * 内容计分有效性事实载体（统一封装帖子与评论的计分判定结果）。
     */
    public record ContentFacts(
            ScoreContentType type,
            long id,
            boolean exists,
            boolean valid,
            boolean deleted,
            long creatorId,
            String creatorName,
            long spaceId,
            String spaceName,
            Instant validSince,
            Instant featuredAt,
            Instant changedAt
    ) {
    }

    /**
     * 将单内容状态行列表按积分来源建立映射。
     */
    public static Map<ScoreSource, ScoreContentStateEntity> indexStatesBySource(List<ScoreContentStateEntity> rows) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<ScoreSource, ScoreContentStateEntity> map = new EnumMap<>(ScoreSource.class);
        for (ScoreContentStateEntity row : rows) {
            ScoreSource source = (row != null && row.getSource() != null) ? ScoreSource.fromCode(row.getSource()) : null;
            if (source != null) {
                map.put(source, row);
            }
        }
        return map;
    }

    /**
     * 将批量状态行按 {@code contentId -> (source -> entity)} 二级分组。
     */
    public static Map<Long, Map<ScoreSource, ScoreContentStateEntity>> groupStatesByContent(
            List<ScoreContentStateEntity> rows
    ) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Map<ScoreSource, ScoreContentStateEntity>> grouped = new HashMap<>();
        for (ScoreContentStateEntity row : rows) {
            ScoreSource source = (row != null && row.getSource() != null) ? ScoreSource.fromCode(row.getSource()) : null;
            if (source != null && row.getContentId() != null) {
                grouped.computeIfAbsent(row.getContentId(), k -> new EnumMap<>(ScoreSource.class)).put(source, row);
            }
        }
        return grouped;
    }

    /**
     * 单次积分状态迁移计划（对应一条只追加账本记录与一次状态行插入或乐观锁更新）。
     */
    public record PlannedChange(
            ScoreSource source,
            ScoreEvent event,
            int delta,
            int points,
            long creatorId,
            String creatorName,
            long spaceId,
            String spaceName,
            LocalDate month,
            Instant occurredAt,
            Instant originOccurredAt,
            ScoreStatus newStatus,
            boolean insert,
            int prevVersion,
            String idempotencyKey
    ) {
        /**
         * 构造对应的只追加账本实体。
         */
        public ScoreLedgerEntity toLedgerEntity(ScoreContentType type, long contentId, Instant now) {
            ScoreLedgerEntity ledger = new ScoreLedgerEntity();
            ledger.setContentType(type.getCode());
            ledger.setContentId(contentId);
            ledger.setSource(source.getCode());
            ledger.setEvent(event.getCode());
            ledger.setDelta(delta);
            ledger.setUserId(creatorId);
            ledger.setUserName(creatorName != null ? creatorName : "");
            ledger.setSpaceId(spaceId);
            ledger.setSpaceName(spaceName != null ? spaceName : "");
            ledger.setAttributedMonth(ScoreTimeHelper.normalizeMonth(month));
            ledger.setOccurredAt(occurredAt);
            ledger.setOriginOccurredAt(originOccurredAt);
            ledger.setIdempotencyKey(idempotencyKey);
            ledger.setCreatedAt(now);
            return ledger;
        }

        /**
         * 构造首次授予对应的内容计分状态实体。
         */
        public ScoreContentStateEntity toNewStateEntity(ScoreContentType type, long contentId, Instant now) {
            ScoreContentStateEntity state = new ScoreContentStateEntity();
            state.setContentType(type.getCode());
            state.setContentId(contentId);
            state.setSource(source.getCode());
            state.setUserId(creatorId);
            state.setSpaceId(spaceId);
            state.setAttributedMonth(ScoreTimeHelper.normalizeMonth(month));
            state.setPoints(points);
            state.setStatus(newStatus.getCode());
            state.setFirstOccurredAt(occurredAt);
            state.setUpdatedAt(now);
            state.setVersion(0);
            return state;
        }
    }
}
