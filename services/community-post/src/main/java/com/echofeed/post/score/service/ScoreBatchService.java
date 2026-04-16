package com.echofeed.post.score.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.score.entity.ScoreCreatorMonthSnapshotEntity;
import com.echofeed.post.score.entity.ScoreMonthPublicationEntity;
import com.echofeed.post.score.entity.ScoreSnapshotBatchEntity;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import com.echofeed.post.score.enums.ScoreBatchStatus;
import com.echofeed.post.score.manager.ScoreCalculationManager;
import com.echofeed.post.score.mapper.ScoreCreatorMonthSnapshotMapper;
import com.echofeed.post.score.mapper.ScoreLedgerMapper;
import com.echofeed.post.score.mapper.ScoreMonthPublicationMapper;
import com.echofeed.post.score.mapper.ScoreSnapshotBatchMapper;
import com.echofeed.post.score.mapper.ScoreSpaceMonthSnapshotMapper;
import com.echofeed.post.score.util.ScoreTimeHelper;
import com.echofeed.post.score.vo.BatchRunVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 月度贡献积分快照批次构建与原子发布服务：
 * <ul>
 *     <li>通过 PG {@code ON CONFLICT ... RETURNING id} 抢占批次，并保留超时僵死 {@code RUNNING} 批次自动回收条件；</li>
 *     <li>月度空间与创作者汇总全面下推 PostgreSQL {@code GROUP BY} 执行，彻底消除全表账本加载入 JVM 内存的 OOM 风险；</li>
 *     <li>快照覆盖写入、月度指针单调推进与批次终态标记在单一数据库事务内原子完成。</li>
 * </ul>
 */
@Slf4j
@Service
public class ScoreBatchService {

    private static final int BATCH_INSERT_CHUNK_SIZE = 500;

    private final ScoreReconcileService reconcileService;
    private final ScoreCalculationManager calculationManager;
    private final ScoreSnapshotBatchMapper batchMapper;
    private final ScoreLedgerMapper ledgerMapper;
    private final ScoreMonthPublicationMapper publicationMapper;
    private final ScoreSpaceMonthSnapshotMapper spaceSnapshotMapper;
    private final ScoreCreatorMonthSnapshotMapper creatorSnapshotMapper;
    private final PostTransactionHelper txHelper;

    public ScoreBatchService(
            ScoreReconcileService reconcileService,
            ScoreCalculationManager calculationManager,
            ScoreSnapshotBatchMapper batchMapper,
            ScoreLedgerMapper ledgerMapper,
            ScoreMonthPublicationMapper publicationMapper,
            ScoreSpaceMonthSnapshotMapper spaceSnapshotMapper,
            ScoreCreatorMonthSnapshotMapper creatorSnapshotMapper,
            PostTransactionHelper txHelper
    ) {
        this.reconcileService = reconcileService;
        this.calculationManager = calculationManager;
        this.batchMapper = batchMapper;
        this.ledgerMapper = ledgerMapper;
        this.publicationMapper = publicationMapper;
        this.spaceSnapshotMapper = spaceSnapshotMapper;
        this.creatorSnapshotMapper = creatorSnapshotMapper;
        this.txHelper = txHelper != null ? txHelper : PostTransactionHelper.noOp();
    }

    /**
     * 返回当前时刻。
     */
    public Instant now() {
        return calculationManager.now();
    }

    /**
     * 积分模块是否已启用。
     */
    public boolean isEnabled() {
        return calculationManager.isEnabled();
    }

    /**
     * 管理端手动触发入口：解析并严格校验 {@code cutoff_at}（留空默认取最近一次 12:00 Asia/Shanghai），随后执行批次发布。
     */
    public BatchRunVO runBatch(String rawCutoffAt) {
        Instant now = calculationManager.now();
        Instant cutoff = ScoreTimeHelper.latestCutoff(now);
        if (rawCutoffAt != null && !rawCutoffAt.isBlank()) {
            Instant parsed;
            try {
                parsed = OffsetDateTime.parse(rawCutoffAt.trim()).toInstant();
            } catch (Exception ex) {
                throw new BusinessException(PostErrorCode.PARAM_INVALID, "cutoff_at must be a past 12:00 Asia/Shanghai");
            }
            if (!parsed.equals(ScoreTimeHelper.cutoffFor(parsed)) || parsed.isAfter(now)) {
                throw new BusinessException(PostErrorCode.PARAM_INVALID, "cutoff_at must be a past 12:00 Asia/Shanghai");
            }
            cutoff = parsed;
        }
        return runBatch(cutoff);
    }

    /**
     * 生成并原子发布指定截止时间点对应的月度贡献榜快照；同一 cutoff 仅成功一次，失败或超时僵死后允许重跑。
     */
    public BatchRunVO runBatch(Instant cutoff) {
        String cutoffText = ScoreTimeHelper.formatRfc3339(cutoff);
        Instant startAt = calculationManager.startAt();
        if (startAt == null || cutoff == null || cutoff.isBefore(startAt)) {
            return new BatchRunVO(0L, cutoffText, true, 0);
        }
        List<LocalDate> months = ScoreTimeHelper.monthsBetween(startAt, cutoff);
        long batchId = startBatch(cutoff, months, calculationManager.now());
        if (batchId <= 0L) {
            return new BatchRunVO(0L, cutoffText, true, months.size());
        }
        try {
            buildAndPublish(batchId, cutoff, months);
            return new BatchRunVO(batchId, cutoffText, false, months.size());
        } catch (RuntimeException ex) {
            String cause = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            failBatchSafely(batchId, months, cause, calculationManager.now());
            throw ex;
        }
    }

    /**
     * 抢占同一 cutoff 的快照生成批次（含僵死 RUNNING 超时回收），已成功或仍在运行中时返回 0。
     */
    long startBatch(Instant cutoff, List<LocalDate> months, Instant now) {
        Instant effectiveNow = now != null ? now : Instant.now();
        Instant staleBefore = effectiveNow.minus(calculationManager.batchRunningTimeout());
        Long id = batchMapper.startBatch(
                cutoff,
                ScoreBatchStatus.RUNNING.getCode(),
                ScoreTimeHelper.formatDateArrayLiteral(months),
                effectiveNow,
                ScoreBatchStatus.FAILED.getCode(),
                staleBefore
        );
        return id != null ? id : 0L;
    }

    private void buildAndPublish(long batchId, Instant cutoff, List<LocalDate> months) {
        // 1. 批次快照前全量对账，确保账本严格对齐内容最新状态
        reconcileService.reconcileAll();

        // 2. 加载各月已有发布指针，用于历史月份修订检测
        Map<LocalDate, ScoreMonthPublicationEntity> prevPublications = loadPublicationsByMonths(months);
        Set<Long> excludedSpaceIds = calculationManager.excludedSpaceIds();
        Instant publishedAt = calculationManager.now();
        LocalDate currentMonth = ScoreTimeHelper.monthOf(cutoff);

        List<ScoreSpaceMonthSnapshotEntity> allSpaceSnapshots = new ArrayList<>();
        List<ScoreCreatorMonthSnapshotEntity> allCreatorSnapshots = new ArrayList<>();
        List<ScoreMonthPublicationEntity> publications = new ArrayList<>(months.size());

        // 3. 按单月将汇总统计下推 PG GROUP BY，彻底消除全表账本 OOM
        for (LocalDate month : months) {
            LocalDate normalizedMonth = ScoreTimeHelper.normalizeMonth(month);
            List<ScoreSpaceMonthSnapshotEntity> rawSpaces = ledgerMapper.aggregateSpaceSnapshots(normalizedMonth, cutoff);
            List<ScoreSpaceMonthSnapshotEntity> rankedSpaces =
                    ScoreCalculationManager.rankSpaceSnapshots(rawSpaces, excludedSpaceIds);
            for (ScoreSpaceMonthSnapshotEntity row : rankedSpaces) {
                row.setBatchId(batchId);
                row.setMonth(normalizedMonth);
                if (row.getSpaceName() == null) {
                    row.setSpaceName("");
                }
                allSpaceSnapshots.add(row);
            }

            List<ScoreCreatorMonthSnapshotEntity> rawCreators = ledgerMapper.aggregateCreatorSnapshots(normalizedMonth, cutoff);
            if (rawCreators != null) {
                for (ScoreCreatorMonthSnapshotEntity row : rawCreators) {
                    row.setBatchId(batchId);
                    row.setMonth(normalizedMonth);
                    if (row.getUserName() == null) {
                        row.setUserName("");
                    }
                    allCreatorSnapshots.add(row);
                }
            }

            ScoreMonthPublicationEntity pub = new ScoreMonthPublicationEntity();
            pub.setMonth(normalizedMonth);
            pub.setBatchId(batchId);
            pub.setCutoffAt(cutoff);
            pub.setPublishedAt(publishedAt);
            pub.setDelayed(false);
            boolean revised = false;
            ScoreMonthPublicationEntity oldPub = prevPublications.get(normalizedMonth);
            if (oldPub != null && normalizedMonth.isBefore(currentMonth)) {
                revised = Boolean.TRUE.equals(oldPub.getRevised())
                        || isMonthChanged(oldPub.getBatchId(), normalizedMonth, rankedSpaces);
            }
            pub.setRevised(revised);
            publications.add(pub);
        }

        // 4. 在单一数据库事务内原子落盘快照、单调推进发布指针并标记批次成功
        publishInTx(batchId, publishedAt, allSpaceSnapshots, allCreatorSnapshots, publications);
    }

    private void publishInTx(
            long batchId,
            Instant publishedAt,
            List<ScoreSpaceMonthSnapshotEntity> spaces,
            List<ScoreCreatorMonthSnapshotEntity> creators,
            List<ScoreMonthPublicationEntity> publications
    ) {
        txHelper.executeVoid(() -> {
            spaceSnapshotMapper.delete(new LambdaQueryWrapper<ScoreSpaceMonthSnapshotEntity>()
                    .eq(ScoreSpaceMonthSnapshotEntity::getBatchId, batchId));
            creatorSnapshotMapper.delete(new LambdaQueryWrapper<ScoreCreatorMonthSnapshotEntity>()
                    .eq(ScoreCreatorMonthSnapshotEntity::getBatchId, batchId));

            if (!spaces.isEmpty()) {
                for (int i = 0; i < spaces.size(); i += BATCH_INSERT_CHUNK_SIZE) {
                    spaceSnapshotMapper.insertBatch(spaces.subList(i, Math.min(i + BATCH_INSERT_CHUNK_SIZE, spaces.size())));
                }
            }
            if (!creators.isEmpty()) {
                for (int i = 0; i < creators.size(); i += BATCH_INSERT_CHUNK_SIZE) {
                    creatorSnapshotMapper.insertBatch(creators.subList(i, Math.min(i + BATCH_INSERT_CHUNK_SIZE, creators.size())));
                }
            }
            for (ScoreMonthPublicationEntity pub : publications) {
                publicationMapper.upsertMonotonic(pub);
            }
            batchMapper.update(null, new LambdaUpdateWrapper<ScoreSnapshotBatchEntity>()
                    .eq(ScoreSnapshotBatchEntity::getId, batchId)
                    .set(ScoreSnapshotBatchEntity::getStatus, ScoreBatchStatus.SUCCEEDED.getCode())
                    .set(ScoreSnapshotBatchEntity::getFinishedAt, publishedAt)
                    .set(ScoreSnapshotBatchEntity::getError, null));
        });
    }

    private void failBatchSafely(long batchId, List<LocalDate> months, String cause, Instant now) {
        try {
            txHelper.executeVoid(() -> {
                batchMapper.update(null, new LambdaUpdateWrapper<ScoreSnapshotBatchEntity>()
                        .eq(ScoreSnapshotBatchEntity::getId, batchId)
                        .set(ScoreSnapshotBatchEntity::getStatus, ScoreBatchStatus.FAILED.getCode())
                        .set(ScoreSnapshotBatchEntity::getFinishedAt, now)
                        .set(ScoreSnapshotBatchEntity::getError, cause));
                if (months != null && !months.isEmpty()) {
                    List<LocalDate> normalized = months.stream().map(ScoreTimeHelper::normalizeMonth).toList();
                    publicationMapper.markDelayedIfOlderThanBatch(batchId, normalized);
                }
            });
        } catch (Exception failEx) {
            log.warn("标记积分快照批次失败异常 batchId={}: {}", batchId, failEx.getMessage());
        }
    }

    private Map<LocalDate, ScoreMonthPublicationEntity> loadPublicationsByMonths(List<LocalDate> months) {
        if (months == null || months.isEmpty()) {
            return Collections.emptyMap();
        }
        List<LocalDate> normalized = months.stream().map(ScoreTimeHelper::normalizeMonth).toList();
        List<ScoreMonthPublicationEntity> rows = publicationMapper.selectList(
                new LambdaQueryWrapper<ScoreMonthPublicationEntity>()
                        .in(ScoreMonthPublicationEntity::getMonth, normalized)
        );
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<LocalDate, ScoreMonthPublicationEntity> map = new LinkedHashMap<>(rows.size());
        for (ScoreMonthPublicationEntity row : rows) {
            if (row != null && row.getMonth() != null) {
                map.put(ScoreTimeHelper.normalizeMonth(row.getMonth()), row);
            }
        }
        return map;
    }

    private boolean isMonthChanged(long oldBatchId, LocalDate month, List<ScoreSpaceMonthSnapshotEntity> currentSpaces) {
        List<ScoreSpaceMonthSnapshotEntity> oldRows = spaceSnapshotMapper.selectSnapshots(oldBatchId, month, null, 0, 0);
        return ScoreCalculationManager.isMonthSnapshotChanged(oldRows, currentSpaces);
    }
}
