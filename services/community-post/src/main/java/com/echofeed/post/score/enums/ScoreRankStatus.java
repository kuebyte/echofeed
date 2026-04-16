package com.echofeed.post.score.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 月度贡献榜状态枚举与权限拒绝原因码常量。
 */
@Getter
@RequiredArgsConstructor
public enum ScoreRankStatus {

    /**
     * 正常已发布快照
     */
    OK("OK"),

    /**
     * 当月首批 12:00 快照尚未产出（宽限期内显示统计中）
     */
    PENDING_FIRST_BATCH("PENDING_FIRST_BATCH"),

    /**
     * 最新快照批次失败，当前展示上一次成功版本并提示延迟
     */
    DELAYED("DELAYED"),

    /**
     * 无任何成功快照（历史月缺失或首批已过宽限仍失败）
     */
    NO_SNAPSHOT("NO_SNAPSHOT");

    /**
     * 非 Top 3 且非当前用户所属空间访问空间贡献明细时的稳定业务原因码
     */
    public static final String REASON_SPACE_DETAIL_FORBIDDEN = "space_detail_forbidden";

    private final String code;
}
