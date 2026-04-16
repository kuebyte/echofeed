package com.echofeed.post.score.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.common.FlexibleIdParser;
import com.echofeed.post.common.PublicPostBatchReader;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.score.converter.ScoreConverter;
import com.echofeed.post.score.entity.ScoreCreatorMonthSnapshotEntity;
import com.echofeed.post.score.entity.ScoreMonthPublicationEntity;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import com.echofeed.post.score.enums.ScoreContentType;
import com.echofeed.post.score.enums.ScoreRankStatus;
import com.echofeed.post.score.enums.ScoreSource;
import com.echofeed.post.score.manager.ScoreCalculationManager;
import com.echofeed.post.score.mapper.ScoreContentMapper;
import com.echofeed.post.score.mapper.ScoreCreatorMonthSnapshotMapper;
import com.echofeed.post.score.mapper.ScoreMonthPublicationMapper;
import com.echofeed.post.score.mapper.ScoreSpaceMonthSnapshotMapper;
import com.echofeed.post.score.util.ScoreTimeHelper;
import com.echofeed.post.score.vo.FeaturedPostsVO;
import com.echofeed.post.score.vo.MySpaceRankVO;
import com.echofeed.post.score.vo.ScoreRuleItemVO;
import com.echofeed.post.score.vo.ScoreRulesVO;
import com.echofeed.post.score.vo.SpaceDetailVO;
import com.echofeed.post.score.vo.SpaceRankVO;
import com.echofeed.post.vo.post.PostDetailVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * C 端社区月度贡献榜查询服务：负责总榜 Top 3、空间创作者明细鉴权与分页、空间精选帖详情拼装及规则查询。
 */
@Slf4j
@Service
public class ContributionRankQueryService {

    public static final int TOP_SPACE_LIMIT = 3;

    private final ScoreCalculationManager calculationManager;
    private final ScoreMonthPublicationMapper publicationMapper;
    private final ScoreSpaceMonthSnapshotMapper spaceSnapshotMapper;
    private final ScoreCreatorMonthSnapshotMapper creatorSnapshotMapper;
    private final ScoreContentMapper contentMapper;
    private final ScoreConverter scoreConverter;
    private final AccountManager accountManager;
    private final PublicPostBatchReader publicPostBatchReader;

    public ContributionRankQueryService(
            ScoreCalculationManager calculationManager,
            ScoreMonthPublicationMapper publicationMapper,
            ScoreSpaceMonthSnapshotMapper spaceSnapshotMapper,
            ScoreCreatorMonthSnapshotMapper creatorSnapshotMapper,
            ScoreContentMapper contentMapper,
            ScoreConverter scoreConverter,
            @Nullable AccountManager accountManager,
            @Nullable PublicPostBatchReader publicPostBatchReader
    ) {
        this.calculationManager = calculationManager;
        this.publicationMapper = publicationMapper;
        this.spaceSnapshotMapper = spaceSnapshotMapper;
        this.creatorSnapshotMapper = creatorSnapshotMapper;
        this.contentMapper = contentMapper;
        this.scoreConverter = scoreConverter != null ? scoreConverter : ScoreConverter.INSTANCE;
        this.accountManager = accountManager;
        this.publicPostBatchReader = publicPostBatchReader;
    }

    /**
     * C 端月度贡献榜首页查询（解析月份并委托核心查询）。
     */
    public SpaceRankVO spaceRank(String rawMonth, long mySpaceId) {
        LocalDate month = calculationManager.resolveMonth(rawMonth);
        return spaceRank(month, mySpaceId, "");
    }

    /**
     * C 端月度贡献榜首页：Top 3 空间 + 当前用户所属空间摘要（无空间返回 {@code no_space=true, my_space=null}）。
     */
    public SpaceRankVO spaceRank(LocalDate month, long mySpaceId, String mySpaceName) {
        LocalDate normalized = ScoreTimeHelper.normalizeMonth(month);
        ScoreMonthPublicationEntity pub = findPublication(normalized);
        String status = calculationManager.resolveRankStatus(pub, normalized);

        SpaceRankVO out = new SpaceRankVO();
        out.setStatus(status);
        out.setMonth(ScoreTimeHelper.formatMonth(normalized));
        out.setMonths(calculationManager.availableMonths());
        out.setTopSpaces(new ArrayList<>());
        out.setNoSpace(mySpaceId <= 0L);

        if (mySpaceId > 0L) {
            out.setMySpace(new MySpaceRankVO(mySpaceId, nonNull(mySpaceName), 0));
        }
        if (pub == null) {
            enrichMySpaceNameIfEmpty(out.getMySpace());
            return out;
        }

        out.setPublishedAt(ScoreTimeHelper.formatRfc3339(pub.getPublishedAt()));
        out.setRevised(Boolean.TRUE.equals(pub.getRevised()));

        List<ScoreSpaceMonthSnapshotEntity> topRows = spaceSnapshotMapper.selectSnapshots(
                pub.getBatchId(), normalized, null, 0, TOP_SPACE_LIMIT);
        if (topRows != null) {
            for (ScoreSpaceMonthSnapshotEntity row : topRows) {
                if (row != null && row.getRank() != null) {
                    out.getTopSpaces().add(scoreConverter.toRankedSpaceVO(row));
                }
            }
        }

        if (out.getMySpace() != null) {
            ScoreSpaceMonthSnapshotEntity mine = findSpaceSnapshot(pub.getBatchId(), normalized, mySpaceId);
            if (mine != null) {
                out.getMySpace().setScore(mine.getTotalPoints() != null ? mine.getTotalPoints() : 0);
                if (mine.getSpaceName() != null && !mine.getSpaceName().isBlank()) {
                    out.getMySpace().setSpaceName(mine.getSpaceName());
                }
            }
            enrichMySpaceNameIfEmpty(out.getMySpace());
        }
        return out;
    }

    /**
     * C 端空间贡献明细（解析查询参数；非法 {@code size} 静默回退 0，严格保留外部契约）。
     */
    public SpaceDetailVO spaceDetail(
            String rawMonth,
            long viewerSpaceId,
            String rawSpaceId,
            String cursor,
            String rawSize
    ) {
        LocalDate month = calculationManager.resolveMonth(rawMonth);
        long targetSpaceId = requireSpaceId(rawSpaceId);
        int size = ScoreTimeHelper.parseIntOrZero(rawSize);
        return spaceDetail(month, viewerSpaceId, targetSpaceId, cursor, size);
    }

    /**
     * C 端空间贡献明细：仅允许查看当月 Top 3 空间或当前登录用户所属空间，其余抛出 HTTP 403 + {@code reason="space_detail_forbidden"}。
     */
    public SpaceDetailVO spaceDetail(
            LocalDate month,
            long viewerSpaceId,
            long targetSpaceId,
            String cursor,
            int rawSize
    ) {
        LocalDate normalized = ScoreTimeHelper.normalizeMonth(month);
        ScoreMonthPublicationEntity pub = findPublication(normalized);
        String status = calculationManager.resolveRankStatus(pub, normalized);

        SpaceDetailVO out = new SpaceDetailVO();
        out.setStatus(status);
        out.setSpaceId(targetSpaceId);
        out.setMonth(ScoreTimeHelper.formatMonth(normalized));
        out.setCreators(new ArrayList<>());

        if (pub == null) {
            if (viewerSpaceId <= 0L || targetSpaceId != viewerSpaceId) {
                throw spaceDetailForbidden();
            }
            return out;
        }

        ScoreSpaceMonthSnapshotEntity snapshot = findSpaceSnapshot(pub.getBatchId(), normalized, targetSpaceId);
        boolean allowed = viewerSpaceId > 0L && targetSpaceId == viewerSpaceId;
        if (!allowed && snapshot != null && snapshot.getRank() != null) {
            int rank = snapshot.getRank();
            allowed = rank >= 1 && rank <= TOP_SPACE_LIMIT;
        }
        if (!allowed) {
            throw spaceDetailForbidden();
        }

        if (snapshot != null) {
            out.setSpaceName(nonNull(snapshot.getSpaceName()));
            out.setScore(snapshot.getTotalPoints() != null ? snapshot.getTotalPoints() : 0);
            out.setFeaturedPostCount(snapshot.getFeaturedPostCount() != null ? snapshot.getFeaturedPostCount() : 0);
        }

        int[] page = ScoreTimeHelper.parseCursorPage(cursor, rawSize);
        int offset = page[0];
        int size = page[1];

        Long countObj = creatorSnapshotMapper.selectCount(new LambdaQueryWrapper<ScoreCreatorMonthSnapshotEntity>()
                .eq(ScoreCreatorMonthSnapshotEntity::getBatchId, pub.getBatchId())
                .eq(ScoreCreatorMonthSnapshotEntity::getMonth, normalized)
                .eq(ScoreCreatorMonthSnapshotEntity::getSpaceId, targetSpaceId)
                .gt(ScoreCreatorMonthSnapshotEntity::getPoints, 0));
        long total = countObj != null ? countObj : 0L;

        List<ScoreCreatorMonthSnapshotEntity> rows = total > 0L
                ? creatorSnapshotMapper.selectPositiveCreators(pub.getBatchId(), normalized, targetSpaceId, offset, size)
                : List.of();
        List<ScoreCreatorMonthSnapshotEntity> safeRows = rows != null ? rows : List.of();

        for (int i = 0; i < safeRows.size(); i++) {
            out.getCreators().add(scoreConverter.toCreatorScoreItemVO(safeRows.get(i), offset + i + 1));
        }
        out.setCreatorTotal(total);
        out.setNextCursor(ScoreTimeHelper.nextCursor(offset, safeRows.size(), size, total));
        return out;
    }

    /**
     * C 端空间月度精选帖子分页与公开帖子详情拼装（解析查询参数；非法 {@code size} 静默回退 0）。
     */
    public FeaturedPostsVO featuredPosts(
            String rawMonth,
            String rawSpaceId,
            long viewerUserId,
            String cursor,
            String rawSize
    ) {
        LocalDate month = calculationManager.resolveMonth(rawMonth);
        long spaceId = requireSpaceId(rawSpaceId);
        int size = ScoreTimeHelper.parseIntOrZero(rawSize);
        return featuredPosts(month, spaceId, viewerUserId, cursor, size);
    }

    /**
     * 分页查询指定空间某月实时可见的精选帖子 ID 并批量补全强类型 {@link PostDetailVO} 详情列表。
     */
    public FeaturedPostsVO featuredPosts(
            LocalDate month,
            long spaceId,
            long viewerUserId,
            String cursor,
            int rawSize
    ) {
        LocalDate normalized = ScoreTimeHelper.normalizeMonth(month);
        int[] page = ScoreTimeHelper.parseCursorPage(cursor, rawSize);
        int offset = page[0];
        int size = page[1];

        List<Long> rawIds = contentMapper.selectFeaturedPostIds(normalized, spaceId, offset, size);
        long total = contentMapper.countFeaturedPosts(normalized, spaceId);

        List<Long> postIds = new ArrayList<>(rawIds != null ? rawIds.size() : 0);
        if (rawIds != null) {
            for (Long id : rawIds) {
                if (id != null && id > 0L) {
                    postIds.add(id);
                }
            }
        }

        String spaceName = resolveSpaceName(normalized, spaceId);
        List<PostDetailVO> list = new ArrayList<>(postIds.size());
        if (!postIds.isEmpty() && publicPostBatchReader != null) {
            List<?> details = publicPostBatchReader.batchGetPublicPostDetails(postIds, viewerUserId);
            if (details != null) {
                for (Object item : details) {
                    if (item instanceof PostDetailVO detailVO) {
                        list.add(detailVO);
                    }
                }
            }
        }
        String next = ScoreTimeHelper.nextCursor(offset, postIds.size(), size, total);
        return new FeaturedPostsVO(spaceName, total, list, next);
    }

    /**
     * 公开贡献积分规则与可选月份列表（免鉴权）。
     */
    public ScoreRulesVO rules() {
        List<ScoreRuleItemVO> items = List.of(
                new ScoreRuleItemVO(
                        ScoreContentType.POST.getLabel(),
                        ScoreSource.POST_BASE.getPoints(),
                        ScoreSource.POST_FEATURED.getPoints()
                ),
                new ScoreRuleItemVO(
                        ScoreContentType.COMMENT.getLabel(),
                        ScoreSource.COMMENT_BASE.getPoints(),
                        ScoreSource.COMMENT_FEATURED.getPoints()
                )
        );
        return new ScoreRulesVO(items, calculationManager.availableMonths());
    }

    // -------------------------------------------------------------------------
    // 内部辅助查询
    // -------------------------------------------------------------------------

    private ScoreMonthPublicationEntity findPublication(LocalDate normalizedMonth) {
        if (normalizedMonth == null) {
            return null;
        }
        return publicationMapper.selectOne(new LambdaQueryWrapper<ScoreMonthPublicationEntity>()
                .eq(ScoreMonthPublicationEntity::getMonth, normalizedMonth)
                .last("LIMIT 1"));
    }

    private ScoreSpaceMonthSnapshotEntity findSpaceSnapshot(long batchId, LocalDate normalizedMonth, long spaceId) {
        if (spaceId <= 0L) {
            return null;
        }
        return spaceSnapshotMapper.selectOne(new LambdaQueryWrapper<ScoreSpaceMonthSnapshotEntity>()
                .eq(ScoreSpaceMonthSnapshotEntity::getBatchId, batchId)
                .eq(ScoreSpaceMonthSnapshotEntity::getMonth, normalizedMonth)
                .eq(ScoreSpaceMonthSnapshotEntity::getSpaceId, spaceId)
                .last("LIMIT 1"));
    }

    private String resolveSpaceName(LocalDate normalizedMonth, long spaceId) {
        String spaceName = "";
        try {
            ScoreMonthPublicationEntity pub = findPublication(normalizedMonth);
            if (pub != null) {
                ScoreSpaceMonthSnapshotEntity snap = findSpaceSnapshot(pub.getBatchId(), normalizedMonth, spaceId);
                if (snap != null && snap.getSpaceName() != null) {
                    spaceName = snap.getSpaceName();
                }
            }
        } catch (Exception ex) {
            log.debug("读取精选帖子所属空间名称快照失败 spaceId={}: {}", spaceId, ex.getMessage());
        }
        if (spaceName.isBlank() && accountManager != null) {
            spaceName = nonNull(accountManager.getSpaceName(spaceId));
        }
        return spaceName;
    }

    private void enrichMySpaceNameIfEmpty(MySpaceRankVO mySpace) {
        if (mySpace == null || mySpace.getSpaceId() == null || mySpace.getSpaceId() <= 0L) {
            return;
        }
        if (mySpace.getSpaceName() != null && !mySpace.getSpaceName().isBlank()) {
            return;
        }
        if (accountManager != null) {
            String resolved = accountManager.getSpaceName(mySpace.getSpaceId());
            if (resolved != null && !resolved.isBlank()) {
                mySpace.setSpaceName(resolved);
            }
        }
    }

    private static long requireSpaceId(String rawSpaceId) {
        long spaceId = FlexibleIdParser.parsePositiveOrZero(rawSpaceId);
        if (spaceId <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "invalid space_id");
        }
        return spaceId;
    }

    private static BusinessException spaceDetailForbidden() {
        return new BusinessException(
                HttpStatus.FORBIDDEN.value(),
                HttpStatus.FORBIDDEN.value(),
                "暂无查看该空间贡献明细的权限",
                ScoreRankStatus.REASON_SPACE_DETAIL_FORBIDDEN
        );
    }

    private static String nonNull(String s) {
        return s != null ? s : "";
    }
}
