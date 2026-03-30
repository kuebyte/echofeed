package com.echofeed.pool.entity;

/**
 * 批量防外键毒丸统计自增写入项（供 {@code PostStatisticsMapper.xml} 分块 {@code <foreach>} 使用）。
 *
 * @param postId             帖子主键 ID（必须为正数）
 * @param validViewDelta     有效浏览 UV 增量
 * @param finishReadDelta    完读 UV 增量
 * @param exposureCountDelta 累计曝光增量
 * @param pageViewDelta      页面浏览 PV 增量
 */
public record PostStatsBatchItem(
        long postId,
        long validViewDelta,
        long finishReadDelta,
        long exposureCountDelta,
        long pageViewDelta
) {
}
