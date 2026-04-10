package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.echofeed.post.common.FlexibleTimeParser;
import com.echofeed.post.common.SqlLikeUtils;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.dto.post.PostDashboardReqDTO;
import com.echofeed.post.entity.PostDashboardRow;
import com.echofeed.post.enums.ContentSource;
import com.echofeed.post.mapper.PostMapper;
import com.echofeed.post.vo.common.PageListVO;
import com.echofeed.post.vo.post.DashboardPostVO;
import com.echofeed.post.vo.tag.TagVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 运营数据看板查询服务：
 * 所有统计指标排序与分页全部下推 PostgreSQL（{@code posts LEFT JOIN post_statistics} + 静态白名单 {@code ORDER BY}），
 * 彻底消除原 {@code LIMIT 1000} 内存排序截断缺陷。
 */
@Service
@RequiredArgsConstructor
public class PostDashboardService {

    private final PostMapper postMapper;
    private final TagService tagService;
    private final CommunityPostProperties properties;

    /**
     * 分页查询运营数据看板（仅已发布帖子，自动计算点击率/点赞率/完读率并补齐标签列表）。
     */
    public PageListVO<DashboardPostVO> getDashboard(PostDashboardReqDTO req) {
        int maxPageSize = Math.max(properties.getDashboard().getMaxPageSize(), 1);
        int page = (req != null && req.getPage() > 0) ? req.getPage() : 1;
        int pageSize = (req != null && req.getPageSize() > 0) ? Math.min(req.getPageSize(), maxPageSize) : 20;
        String escapedKeyword = req != null ? SqlLikeUtils.escapeLike(req.getKeyword()) : null;
        Long tagId = req != null ? req.getTagId() : null;
        Long tagCategoryId = req != null ? req.getTagCategoryId() : null;
        Integer targetAudience = req != null ? req.getTargetAudience() : null;
        Integer contentSource = req != null ? req.getContentSource() : null;
        String sortBy = (req != null && req.getSortBy() != null) ? req.getSortBy().trim() : "";
        boolean sortAsc = req != null && "asc".equalsIgnoreCase(req.getSortOrder());

        IPage<PostDashboardRow> pageResult = postMapper.selectDashboardPage(
                new Page<>(page, pageSize),
                escapedKeyword,
                tagId,
                tagCategoryId,
                targetAudience,
                contentSource,
                sortBy,
                sortAsc
        );
        if (pageResult == null || pageResult.getTotal() == 0L) {
            return PageListVO.empty();
        }
        List<PostDashboardRow> rows = pageResult.getRecords();
        if (rows == null || rows.isEmpty()) {
            return PageListVO.of(List.of(), pageResult.getTotal());
        }

        List<Long> postIds = rows.stream().map(PostDashboardRow::getId).toList();
        Map<Long, List<TagVO>> tagsMap = tagService.batchGetTagsByPostIds(postIds);

        List<DashboardPostVO> items = new ArrayList<>(rows.size());
        for (PostDashboardRow row : rows) {
            items.add(toDashboardVO(row, tagsMap.getOrDefault(row.getId(), List.of())));
        }
        return PageListVO.of(items, pageResult.getTotal());
    }

    private static DashboardPostVO toDashboardVO(PostDashboardRow row, List<TagVO> tags) {
        long exposure = row.getExposureCount() != null ? row.getExposureCount() : 0L;
        long validView = row.getValidViewCount() != null ? row.getValidViewCount() : 0L;
        long finishRead = row.getFinishReadCount() != null ? row.getFinishReadCount() : 0L;
        long likeCount = row.getRealLikeCount() != null ? row.getRealLikeCount() : 0L;
        long pubSec = (row.getPublishedAt() != null && row.getPublishedAt() > 0L)
                ? row.getPublishedAt()
                : (row.getCreatedAt() != null ? row.getCreatedAt() : 0L);

        DashboardPostVO vo = new DashboardPostVO();
        vo.setPostId(row.getId());
        vo.setTitle(row.getTitle() != null ? row.getTitle() : "");
        vo.setTags(tags != null ? tags : List.of());
        vo.setPublishedAt(pubSec > 0L
                ? FlexibleTimeParser.formatRfc3339(
                        Instant.ofEpochSecond(pubSec).atZone(PostConstants.SHANGHAI_ZONE).toOffsetDateTime())
                : "");
        vo.setTargetAudience(PostDomainRules.normalizeTargetAudience(row.getTargetAudience()));
        vo.setContentSource(row.getContentSource() != null ? row.getContentSource() : ContentSource.CREATOR.getCode());
        vo.setSourceSpace(row.getSourceSpace() != null ? row.getSourceSpace() : "");
        vo.setSourceAuthor(row.getSourceAuthor() != null ? row.getSourceAuthor() : "");
        vo.setExposureCount(exposure);
        vo.setValidViewCount(validView);
        vo.setClickCount(validView);
        vo.setLikeCount(likeCount);
        vo.setFinishReadCount(finishRead);
        vo.setAvgStayDurationSec(0.0);
        vo.setClickRate(safeRate(validView, exposure));
        vo.setLikeRate(safeRate(likeCount, validView));
        vo.setFinishReadRate(safeRate(finishRead, validView));
        return vo;
    }

    private static double safeRate(long numerator, long denominator) {
        if (denominator <= 0L || numerator <= 0L) {
            return 0.0;
        }
        return BigDecimal.valueOf((double) numerator / (double) denominator)
                .setScale(4, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
