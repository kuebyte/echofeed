package com.echofeed.post.score.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.echofeed.api.account.dto.SpaceInfoDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.common.SqlLikeUtils;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.score.converter.ScoreConverter;
import com.echofeed.post.score.dto.ContributionMonthReqDTO;
import com.echofeed.post.score.dto.ScoreRecordsReqDTO;
import com.echofeed.post.score.entity.ScoreContentFeatureRow;
import com.echofeed.post.score.entity.ScoreLedgerEntity;
import com.echofeed.post.score.entity.ScoreLedgerSummaryRow;
import com.echofeed.post.score.entity.ScoreLedgerViewRow;
import com.echofeed.post.score.entity.ScoreMonthPublicationEntity;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import com.echofeed.post.score.enums.ScoreContentType;
import com.echofeed.post.score.enums.ScoreEvent;
import com.echofeed.post.score.enums.ScoreSource;
import com.echofeed.post.score.manager.ScoreCalculationManager;
import com.echofeed.post.score.mapper.ScoreContentMapper;
import com.echofeed.post.score.mapper.ScoreLedgerMapper;
import com.echofeed.post.score.mapper.ScoreMonthPublicationMapper;
import com.echofeed.post.score.mapper.ScoreSpaceMonthSnapshotMapper;
import com.echofeed.post.score.util.ScoreTimeHelper;
import com.echofeed.post.score.vo.ScoreContentFeatureVO;
import com.echofeed.post.score.vo.ScoreOperationVO;
import com.echofeed.post.score.vo.ScoreRecordsVO;
import com.echofeed.post.score.vo.ScoreSourceDeltaVO;
import com.echofeed.post.score.vo.SpaceMonthlyItemVO;
import com.echofeed.post.score.vo.SpaceMonthlyVO;
import com.echofeed.post.score.vo.SpaceRecordsVO;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 管理端贡献积分查询服务：单条内容积分明细、月度空间贡献汇总（含零分空间与 fail-closed 目录校验）、
 * 月度流水明细（单条 SQL 合并 count + sum）以及内容精选与积分批量查询。
 */
@Service
public class AdminScoreQueryService {

    private static final Comparator<SpaceMonthlyItemVO> MONTHLY_SPACE_COMPARATOR = Comparator
            .comparing((SpaceMonthlyItemVO item) -> item.getRank() == null)
            .thenComparing(SpaceMonthlyItemVO::getRank, Comparator.nullsLast(Integer::compareTo))
            .thenComparing(Comparator.comparingInt(SpaceMonthlyItemVO::getTotalPoints).reversed())
            .thenComparingLong(item -> safeLong(item.getSpaceId()));

    private final ScoreCalculationManager calculationManager;
    private final ScoreMonthPublicationMapper publicationMapper;
    private final ScoreSpaceMonthSnapshotMapper spaceSnapshotMapper;
    private final ScoreLedgerMapper ledgerMapper;
    private final ScoreContentMapper contentMapper;
    private final ScoreConverter scoreConverter;
    private final AccountManager accountManager;

    public AdminScoreQueryService(
            ScoreCalculationManager calculationManager,
            ScoreMonthPublicationMapper publicationMapper,
            ScoreSpaceMonthSnapshotMapper spaceSnapshotMapper,
            ScoreLedgerMapper ledgerMapper,
            ScoreContentMapper contentMapper,
            ScoreConverter scoreConverter,
            @Nullable AccountManager accountManager
    ) {
        this.calculationManager = calculationManager;
        this.publicationMapper = publicationMapper;
        this.spaceSnapshotMapper = spaceSnapshotMapper;
        this.ledgerMapper = ledgerMapper;
        this.contentMapper = contentMapper;
        this.scoreConverter = scoreConverter != null ? scoreConverter : ScoreConverter.INSTANCE;
        this.accountManager = accountManager;
    }

    /**
     * 管理端单条内容实时积分变动明细（DTO 入口）。
     */
    public ScoreRecordsVO contentRecords(ScoreRecordsReqDTO req) {
        ScoreContentType contentType = ScoreContentType.fromCode(req.getContentType());
        if (contentType == null) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid content_type");
        }
        return contentRecords(
                contentType, req.getContentId(),
                req.getPage() != null ? req.getPage() : 1,
                req.getPageSize() != null ? req.getPageSize() : 0);
    }

    /**
     * 管理端单条内容积分明细（按 occurred_at 升序，合并同一事件与同一操作秒的多来源变动）。
     */
    public ScoreRecordsVO contentRecords(ScoreContentType type, long contentId, int rawPage, int rawSize) {
        List<ScoreLedgerEntity> rows = (type != null && contentId > 0L)
                ? ledgerMapper.selectList(new LambdaQueryWrapper<ScoreLedgerEntity>()
                        .eq(ScoreLedgerEntity::getContentType, type.getCode())
                        .eq(ScoreLedgerEntity::getContentId, contentId)
                        .orderByAsc(ScoreLedgerEntity::getOccurredAt, ScoreLedgerEntity::getId))
                : List.of();

        List<ScoreOperationVO> merged = new ArrayList<>();
        int totalPoints = 0;
        if (rows != null) {
            for (ScoreLedgerEntity row : rows) {
                int delta = safeInt(row.getDelta());
                totalPoints += delta;
                String op = ScoreEvent.eventCode(safeInt(row.getEvent()));
                long operatedAt = row.getOccurredAt() != null ? row.getOccurredAt().getEpochSecond() : 0L;
                long originAt = row.getOriginOccurredAt() != null ? row.getOriginOccurredAt().getEpochSecond() : 0L;
                ScoreSourceDeltaVO sourceDelta = new ScoreSourceDeltaVO(
                        ScoreSource.sourceCode(safeInt(row.getSource())), delta);

                if (!merged.isEmpty()) {
                    ScoreOperationVO last = merged.getLast();
                    if (op.equals(last.getOperation()) && operatedAt == last.getOperatedAt()) {
                        last.setDelta(last.getDelta() + delta);
                        last.getSources().add(sourceDelta);
                        continue;
                    }
                }
                ScoreOperationVO item = new ScoreOperationVO();
                item.setOperation(op);
                item.setOperatedAt(operatedAt);
                item.setDelta(delta);
                item.setSources(new ArrayList<>(List.of(sourceDelta)));
                item.setCreatorId(safeLong(row.getUserId()));
                item.setSpaceId(safeLong(row.getSpaceId()));
                item.setAttributedMonth(ScoreTimeHelper.formatMonth(row.getAttributedMonth()));
                item.setOriginOccurredAt(originAt);
                merged.add(item);
            }
        }

        ScoreRecordsVO out = new ScoreRecordsVO();
        out.setTotalPoints(totalPoints);
        out.setTotal(merged.size());
        int[] page = ScoreTimeHelper.pageOffset(rawPage, rawSize);
        if (page[0] < merged.size()) {
            out.setList(new ArrayList<>(merged.subList(page[0], Math.min(page[0] + page[1], merged.size()))));
        }
        return out;
    }

    /**
     * 管理端月度空间贡献汇总（DTO 入口）。
     */
    public SpaceMonthlyVO spaceMonthly(ContributionMonthReqDTO body) {
        ContributionMonthReqDTO req = body != null ? body : new ContributionMonthReqDTO();
        LocalDate month = calculationManager.resolveMonth(req.getMonth());
        long spaceId = req.getSpaceId() != null && req.getSpaceId() > 0L ? req.getSpaceId() : 0L;
        String spaceName = req.getSpaceName() != null ? req.getSpaceName().trim() : "";
        return spaceMonthly(
                month, spaceId, spaceName,
                req.getPage() != null ? req.getPage() : 1,
                req.getPageSize() != null ? req.getPageSize() : 0);
    }

    /**
     * 管理端月度空间贡献汇总（直调 {@link AccountManager#listAllValidSpaces()} 补齐零分空间，目录不可用时快速失败）。
     */
    public SpaceMonthlyVO spaceMonthly(LocalDate month, long spaceId, String keyword, int rawPage, int rawSize) {
        LocalDate normalized = ScoreTimeHelper.normalizeMonth(month);
        ScoreMonthPublicationEntity pub = findPublication(normalized);
        SpaceMonthlyVO out = new SpaceMonthlyVO();
        out.setStatus(calculationManager.resolveRankStatus(pub, normalized));
        out.setStartMonth(calculationManager.startMonth());
        out.setList(new ArrayList<>());
        if (pub == null) {
            return out;
        }

        out.setCutoffAt(pub.getCutoffAt() != null ? pub.getCutoffAt().getEpochSecond() : 0L);
        out.setPublishedAt(pub.getPublishedAt() != null ? pub.getPublishedAt().getEpochSecond() : 0L);
        out.setRevised(Boolean.TRUE.equals(pub.getRevised()));
        out.setDelayed(Boolean.TRUE.equals(pub.getDelayed()));

        List<SpaceMonthlyItemVO> allRows = mergeMonthlySpaces(pub.getBatchId(), normalized, spaceId, keyword);
        out.setTotal(allRows.size());
        int[] page = ScoreTimeHelper.pageOffset(rawPage, rawSize);
        if (page[0] < allRows.size()) {
            out.setList(new ArrayList<>(allRows.subList(page[0], Math.min(page[0] + page[1], allRows.size()))));
        }
        return out;
    }

    /**
     * 管理端月度贡献积分明细（DTO 入口）。
     */
    public SpaceRecordsVO monthRecords(ContributionMonthReqDTO body) {
        ContributionMonthReqDTO req = body != null ? body : new ContributionMonthReqDTO();
        LocalDate month = calculationManager.resolveMonth(req.getMonth());
        ScoreContentType contentType = null;
        if (req.getContentType() != null && req.getContentType() != 0) {
            contentType = ScoreContentType.fromCode(req.getContentType());
            if (contentType == null) {
                throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid content_type");
            }
        }
        long spaceId = req.getSpaceId() != null && req.getSpaceId() > 0L ? req.getSpaceId() : 0L;
        String spaceName = req.getSpaceName() != null ? req.getSpaceName().trim() : "";
        return monthRecords(
                month, spaceId, spaceName, contentType,
                req.getPage() != null ? req.getPage() : 1,
                req.getPageSize() != null ? req.getPageSize() : 0);
    }

    /**
     * 管理端月度贡献积分明细（与已发布快照同一截止时刻，单条 SQL 合并 count + sum 统计）。
     */
    public SpaceRecordsVO monthRecords(
            LocalDate month,
            long spaceId,
            String keyword,
            ScoreContentType contentType,
            int rawPage,
            int rawSize
    ) {
        LocalDate normalized = ScoreTimeHelper.normalizeMonth(month);
        ScoreMonthPublicationEntity pub = findPublication(normalized);
        SpaceRecordsVO out = new SpaceRecordsVO();
        out.setStatus(calculationManager.resolveRankStatus(pub, normalized));
        out.setStartMonth(calculationManager.startMonth());
        out.setList(new ArrayList<>());
        if (pub == null) {
            return out;
        }
        out.setCutoffAt(pub.getCutoffAt() != null ? pub.getCutoffAt().getEpochSecond() : 0L);

        int[] page = ScoreTimeHelper.pageOffset(rawPage, rawSize);
        Long spaceIdParam = spaceId > 0L ? spaceId : null;
        String escaped = SqlLikeUtils.escapeLike(keyword);
        String pattern = escaped != null ? "%" + escaped + "%" : null;
        Short contentTypeParam = contentType != null ? contentType.getCode() : null;

        ScoreLedgerSummaryRow summary = ledgerMapper.summarizeMonthLedger(
                normalized, pub.getCutoffAt(), spaceIdParam, pattern, contentTypeParam);
        long total = summary != null ? summary.getTotal() : 0L;
        out.setTotal(total);
        out.setNetPoints(summary != null ? summary.getNetPoints() : 0);
        if (total <= 0L) {
            return out;
        }

        List<Long> ids = ledgerMapper.selectMonthLedgerIds(
                normalized, pub.getCutoffAt(), spaceIdParam, pattern, contentTypeParam, page[0], page[1]);
        if (ids == null || ids.isEmpty()) {
            return out;
        }
        List<ScoreLedgerViewRow> rows = ledgerMapper.selectLedgerViewsByIds(ids);
        if (rows != null) {
            for (ScoreLedgerViewRow row : rows) {
                if (row != null) {
                    out.getList().add(scoreConverter.toSpaceRecordVO(row));
                }
            }
        }
        return out;
    }

    /**
     * 批量读取内容精选状态与实时累计积分 VO 映射。
     */
    public Map<Long, ScoreContentFeatureVO> contentFeatures(ScoreContentType type, List<Long> ids) {
        if (type == null || ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        List<ScoreContentFeatureRow> rows = (type == ScoreContentType.POST)
                ? contentMapper.selectPostContentFeatures(ids)
                : contentMapper.selectCommentContentFeatures(ids);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, ScoreContentFeatureVO> map = new LinkedHashMap<>(rows.size());
        for (ScoreContentFeatureRow row : rows) {
            if (row != null && row.getId() != null) {
                map.put(row.getId(), scoreConverter.toContentFeatureVO(row));
            }
        }
        return map;
    }

    /**
     * 按 ID 升序返回内容精选与积分摘要 VO 列表。
     */
    public List<ScoreContentFeatureVO> contentFeatureList(ScoreContentType type, List<Long> ids) {
        List<ScoreContentFeatureVO> out = new ArrayList<>(contentFeatures(type, ids).values());
        out.sort(Comparator.comparingLong(row -> safeLong(row.getId())));
        return out;
    }

    private List<SpaceMonthlyItemVO> mergeMonthlySpaces(long batchId, LocalDate normalizedMonth, long spaceId, String keyword) {
        if (accountManager == null) {
            throw new IllegalStateException("score: space directory unavailable");
        }
        List<SpaceInfoDTO> validSpaces = accountManager.listAllValidSpaces();
        List<ScoreSpaceMonthSnapshotEntity> snapshots =
                spaceSnapshotMapper.selectSnapshots(batchId, normalizedMonth, null, 0, 0);

        Map<Long, SpaceMonthlyItemVO> byId = new LinkedHashMap<>();
        if (validSpaces != null) {
            for (SpaceInfoDTO sp : validSpaces) {
                if (sp != null && sp.getSpaceId() != null && sp.getSpaceId() > 0L) {
                    SpaceMonthlyItemVO item = new SpaceMonthlyItemVO();
                    item.setSpaceId(sp.getSpaceId());
                    item.setSpaceName(sp.getName() != null ? sp.getName().trim() : "");
                    byId.put(sp.getSpaceId(), item);
                }
            }
        }
        if (snapshots != null) {
            for (ScoreSpaceMonthSnapshotEntity snap : snapshots) {
                if (snap != null) {
                    SpaceMonthlyItemVO item = scoreConverter.toSpaceMonthlyItemVO(snap);
                    byId.put(safeLong(item.getSpaceId()), item);
                }
            }
        }

        String lowerKeyword = keyword != null ? keyword.trim().toLowerCase(Locale.ROOT) : "";
        List<SpaceMonthlyItemVO> filtered = new ArrayList<>();
        for (SpaceMonthlyItemVO row : byId.values()) {
            if (spaceId > 0L && safeLong(row.getSpaceId()) != spaceId) {
                continue;
            }
            if (!lowerKeyword.isEmpty()
                    && !nonNull(row.getSpaceName()).toLowerCase(Locale.ROOT).contains(lowerKeyword)) {
                continue;
            }
            filtered.add(row);
        }
        filtered.sort(MONTHLY_SPACE_COMPARATOR);
        return filtered;
    }

    private ScoreMonthPublicationEntity findPublication(LocalDate normalizedMonth) {
        if (normalizedMonth == null) {
            return null;
        }
        return publicationMapper.selectOne(new LambdaQueryWrapper<ScoreMonthPublicationEntity>()
                .eq(ScoreMonthPublicationEntity::getMonth, normalizedMonth)
                .last("LIMIT 1"));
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
}
