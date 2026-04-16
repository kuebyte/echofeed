package com.echofeed.post.score.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 月度账本流水聚合统计只读投影（单条 SQL 同时返回符合条件的记录总数与净积分和）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ScoreLedgerSummaryRow {

    private long total;
    private int netPoints;
}
