package com.echofeed.post.common;

import com.echofeed.post.constant.PostConstants;
import org.springframework.boot.convert.DurationStyle;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 通用时间与简写时长（如 {@code 72h}、{@code 5s}、{@code 10m}）解析工具。
 */
public final class FlexibleTimeParser {

    private static final DateTimeFormatter DATETIME_SPACE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_ONLY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private FlexibleTimeParser() {
    }

    /**
     * 解析前端或管理端传入的多种时间表示（Unix 秒 / Unix 毫秒 / RFC3339 / yyyy-MM-dd HH:mm:ss / yyyy-MM-dd）。
     */
    public static OffsetDateTime parseFlexible(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.matches("^-?\\d+$")) {
            long val = Long.parseLong(trimmed);
            if (Math.abs(val) > 10_000_000_000L) {
                return Instant.ofEpochMilli(val).atZone(PostConstants.SHANGHAI_ZONE).toOffsetDateTime();
            }
            return Instant.ofEpochSecond(val).atZone(PostConstants.SHANGHAI_ZONE).toOffsetDateTime();
        }
        try {
            return OffsetDateTime.parse(trimmed);
        } catch (Exception ignored) {
        }
        try {
            return Instant.parse(trimmed).atZone(PostConstants.SHANGHAI_ZONE).toOffsetDateTime();
        } catch (Exception ignored) {
        }
        try {
            return LocalDateTime.parse(trimmed, DATETIME_SPACE).atZone(PostConstants.SHANGHAI_ZONE).toOffsetDateTime();
        } catch (Exception ignored) {
        }
        try {
            return LocalDateTime.parse(trimmed).atZone(PostConstants.SHANGHAI_ZONE).toOffsetDateTime();
        } catch (Exception ignored) {
        }
        try {
            return LocalDate.parse(trimmed, DATE_ONLY).atStartOfDay(PostConstants.SHANGHAI_ZONE).toOffsetDateTime();
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * 按天粒度解析截止时间：若仅传入 yyyy-MM-dd，则扩展至当日 23:59:59。
     */
    public static OffsetDateTime parseEndTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() == 10 && trimmed.matches("^\\d{4}-\\d{2}-\\d{2}$")) {
            return LocalDate.parse(trimmed, DATE_ONLY)
                    .atTime(23, 59, 59)
                    .atZone(PostConstants.SHANGHAI_ZONE)
                    .toOffsetDateTime();
        }
        return parseFlexible(trimmed);
    }

    /**
     * 使用 Spring Boot 标准 {@link DurationStyle} 解析简写或 ISO-8601 时长字符串（如 {@code 72h}、{@code 5s}、{@code 500ms}、{@code PT2M}）。
     */
    public static Duration parseDuration(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return DurationStyle.detectAndParse(raw.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * 返回上海时区当前时间。
     */
    public static OffsetDateTime nowShanghai() {
        return OffsetDateTime.now(PostConstants.SHANGHAI_ZONE);
    }

    /**
     * 格式化为标准 yyyy-MM-dd HH:mm:ss（上海时区）。
     */
    public static String formatDateTime(OffsetDateTime dt) {
        if (dt == null) {
            return "";
        }
        return dt.atZoneSameInstant(PostConstants.SHANGHAI_ZONE).format(DATETIME_SPACE);
    }

    /**
     * 格式化为 RFC3339 字符串。
     */
    public static String formatRfc3339(OffsetDateTime dt) {
        if (dt == null) {
            return "";
        }
        return dt.atZoneSameInstant(PostConstants.SHANGHAI_ZONE).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
