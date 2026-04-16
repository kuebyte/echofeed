package com.echofeed.post.score.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 月度贡献榜快照生成批次状态枚举，严格对应 {@code tbl_score_snapshot_batch.status}。
 */
@Getter
@RequiredArgsConstructor
public enum ScoreBatchStatus {

    /**
     * 批次运行中（1）
     */
    RUNNING((short) 1),

    /**
     * 批次已成功（2）
     */
    SUCCEEDED((short) 2),

    /**
     * 批次已失败（3）
     */
    FAILED((short) 3);

    private final short code;
}
