package com.echofeed.pool.entity;

import lombok.Data;

/**
 * 单帖批次统计增量，用于原子批量 UPSERT 写入 {@code post_statistics} 并守卫式同步 Redis 正排 Hash。
 */
@Data
public class PostStatsDelta {

    private long validViewDelta;
    private long finishReadDelta;
    private long exposureCountDelta;
    private long pageViewDelta;

    public void addValidView(long delta) {
        this.validViewDelta += delta;
    }

    public void addFinishRead(long delta) {
        this.finishReadDelta += delta;
    }

    public void addExposure(long delta) {
        this.exposureCountDelta += delta;
    }

    public void addPageView(long delta) {
        this.pageViewDelta += delta;
    }
}
