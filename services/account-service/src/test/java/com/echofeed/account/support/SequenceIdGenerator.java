package com.echofeed.account.support;

import io.github.kuebyte.base.id.GeneratorStats;
import io.github.kuebyte.base.id.IdGenerator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 线程安全的递增发号器测试替身（可设置超过 JS Number.MAX_SAFE_INTEGER 的起始值，用于强校验 StringID 序列化）。
 */
public class SequenceIdGenerator implements IdGenerator {

    private final AtomicLong cursor;

    public SequenceIdGenerator(long initialValue) {
        this.cursor = new AtomicLong(initialValue);
    }

    public void reset(long initialValue) {
        this.cursor.set(initialValue);
    }

    @Override
    public long nextId(String bizTag) {
        return cursor.incrementAndGet();
    }

    @Override
    public List<Long> nextIds(String bizTag, int count) {
        List<Long> ids = new ArrayList<>(Math.max(count, 0));
        for (int i = 0; i < count; i++) {
            ids.add(nextId(bizTag));
        }
        return ids;
    }

    @Override
    public boolean isDegraded(String bizTag) {
        return false;
    }

    @Override
    public Map<String, GeneratorStats> stats() {
        return Collections.emptyMap();
    }
}
