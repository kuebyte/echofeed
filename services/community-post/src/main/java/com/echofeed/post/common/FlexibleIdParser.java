package com.echofeed.post.common;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.enums.PostErrorCode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 兼容 String 与 Number 形态的 64-bit ID 解析工具（防止前端大整数精度丢失）。
 */
public final class FlexibleIdParser {

    private FlexibleIdParser() {
    }

    /**
     * 将任意对象（String / Number）解析为正整数 ID，空值返回 0，非法格式返回 -1。
     */
    public static long parsePositiveOrZero(Object raw) {
        if (raw == null) {
            return 0L;
        }
        if (raw instanceof Number n) {
            long v = n.longValue();
            return v >= 0L ? v : -1L;
        }
        String s = raw.toString().trim();
        if (s.isEmpty()) {
            return 0L;
        }
        try {
            long v = Long.parseLong(s);
            return v >= 0L ? v : -1L;
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }

    /**
     * 解析必填正整数 ID，非法时抛出参数错误异常。
     */
    public static long requirePositive(Object raw, String fieldName) {
        long id = parsePositiveOrZero(raw);
        if (id <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, fieldName + " 必须为正整数");
        }
        return id;
    }

    /**
     * 解析并去重正整数 ID 列表（保持原有顺序）。
     */
    public static List<Long> parsePositiveList(Collection<?> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return List.of();
        }
        Set<Long> unique = new LinkedHashSet<>(rawIds.size());
        for (Object item : rawIds) {
            long id = parsePositiveOrZero(item);
            if (id <= 0L) {
                throw new BusinessException(PostErrorCode.PARAM_INVALID, "ID 列表包含非法元素");
            }
            unique.add(id);
        }
        return new ArrayList<>(unique);
    }
}
